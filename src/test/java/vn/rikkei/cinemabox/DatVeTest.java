package vn.rikkei.cinemabox;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.startsWith;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.sql.PreparedStatement;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

/** Test API đặt vé và huỷ vé: nghiệp vụ, hoàn tác khi thanh toán lỗi, đồng thời. */
@SpringBootTest
@AutoConfigureMockMvc
class DatVeTest {

    @Autowired
    private MockMvc mvc;

    @Autowired
    private JdbcTemplate jdbc;

    // ---------- hàm hỗ trợ ----------

    private long taoSuatChieu(long gia, int soGhe) {
        KeyHolder kh = new GeneratedKeyHolder();
        jdbc.update(con -> {
            PreparedStatement ps = con.prepareStatement(
                    "INSERT INTO showtimes (movie_id, room_id, start_time, price, available_seats) "
                            + "VALUES ((SELECT MIN(id) FROM movies), (SELECT MIN(id) FROM rooms), "
                            + "'2026-12-20 19:00:00', ?, ?)",
                    new String[] {"ID"});
            ps.setLong(1, gia);
            ps.setInt(2, soGhe);
            return ps;
        }, kh);
        return kh.getKey().longValue();
    }

    private long taoKhachHang(String hang) {
        KeyHolder kh = new GeneratedKeyHolder();
        jdbc.update(con -> {
            PreparedStatement ps = con.prepareStatement(
                    "INSERT INTO customers (full_name, email, member_level) VALUES (?, ?, ?)",
                    new String[] {"ID"});
            ps.setString(1, "Khách thử " + hang);
            ps.setString(2, UUID.randomUUID() + "@test.local");
            ps.setString(3, hang);
            return ps;
        }, kh);
        return kh.getKey().longValue();
    }

    private ResultActions dat(long khachId, long suatId, int soVe) throws Exception {
        return mvc.perform(post("/api/bookings")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"customerId\":" + khachId + ",\"showtimeId\":" + suatId
                        + ",\"quantity\":" + soVe + "}"));
    }

    private int datLayMaTrangThai(long khachId, long suatId, int soVe) throws Exception {
        return dat(khachId, suatId, soVe).andReturn().getResponse().getStatus();
    }

    private int soGheCon(long suatId) {
        return jdbc.queryForObject("SELECT available_seats FROM showtimes WHERE id = ?", Integer.class, suatId);
    }

    private long soVeConfirmed(long suatId) {
        return jdbc.queryForObject(
                "SELECT COALESCE(SUM(quantity), 0) FROM bookings WHERE showtime_id = ? AND status = 'CONFIRMED'",
                Long.class, suatId);
    }

    private long soDongVe(long suatId) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM bookings WHERE showtime_id = ?", Long.class, suatId);
    }

    /** Ghế còn lại + vé CONFIRMED = ghế ban đầu; ghế không âm; vé CONFIRMED nào cũng có payment_ref. */
    private void kiemTraBaoToan(long suatId, int ghePhanDau) {
        int con = soGheCon(suatId);
        assertThat(con).isGreaterThanOrEqualTo(0);
        assertThat(con + soVeConfirmed(suatId)).isEqualTo(ghePhanDau);
        Long thieuMa = jdbc.queryForObject(
                "SELECT COUNT(*) FROM bookings WHERE status = 'CONFIRMED' AND payment_ref IS NULL", Long.class);
        assertThat(thieuMa).isZero();
    }

    /** Chạy các việc cùng lúc (cùng bấm nút xuất phát), trả về danh sách mã HTTP. */
    private List<Integer> chayDongThoi(List<Callable<Integer>> viec) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(viec.size());
        CountDownLatch sanSang = new CountDownLatch(viec.size());
        CountDownLatch xuatPhat = new CountDownLatch(1);
        List<Future<Integer>> ketQua = new ArrayList<>();
        for (Callable<Integer> v : viec) {
            ketQua.add(pool.submit(() -> {
                sanSang.countDown();
                xuatPhat.await();
                return v.call();
            }));
        }
        sanSang.await();
        xuatPhat.countDown();
        List<Integer> maTrangThai = new ArrayList<>();
        for (Future<Integer> f : ketQua) {
            maTrangThai.add(f.get(60, TimeUnit.SECONDS));
        }
        pool.shutdown();
        return maTrangThai;
    }

    private static long dem(List<Integer> ds, int ma) {
        return ds.stream().filter(x -> x == ma).count();
    }

    // ---------- nghiệp vụ cơ bản ----------

    @Test
    void datVeThanhCong_tinhTienVaTruGhe() throws Exception {
        long khach = taoKhachHang("STANDARD");
        long suat = taoSuatChieu(80_000, 10);

        dat(khach, suat, 2)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").isNumber())
                .andExpect(jsonPath("$.customerId").value(khach))
                .andExpect(jsonPath("$.showtimeId").value(suat))
                .andExpect(jsonPath("$.quantity").value(2))
                .andExpect(jsonPath("$.totalAmount").value(160_000))
                .andExpect(jsonPath("$.status").value("CONFIRMED"))
                .andExpect(jsonPath("$.paymentRef").value(startsWith("PAY-")))
                .andExpect(jsonPath("$.createdAt").isNotEmpty());

        assertThat(soGheCon(suat)).isEqualTo(8);
        kiemTraBaoToan(suat, 10);
    }

    @Test
    void khachGoldGiam15PhanTramVaLamTronXuong() throws Exception {
        long gold = taoKhachHang("GOLD");
        long suat = taoSuatChieu(99_999, 10);
        // 99.999 x 85 / 100 = 84.999,15 -> làm tròn xuống 84.999
        dat(gold, suat, 1)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.totalAmount").value(84_999));

        long suat2 = taoSuatChieu(75_000, 10);
        dat(gold, suat2, 2)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.totalAmount").value(127_500));
    }

    @Test
    void duLieuSai_400ValidationFailed() throws Exception {
        long khach = taoKhachHang("STANDARD");
        long suat = taoSuatChieu(80_000, 10);

        mvc.perform(post("/api/bookings").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.details[*].field",
                        containsInAnyOrder("customerId", "showtimeId", "quantity")));

        dat(khach, suat, 0).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.details[0].field").value("quantity"));
        dat(khach, suat, 9).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("VALIDATION_FAILED"));

        assertThat(soGheCon(suat)).isEqualTo(10);
        assertThat(soDongVe(suat)).isZero();
    }

    @Test
    void jsonHongHoacQuantityKhongPhaiSo_400BadRequestKhong500() throws Exception {
        mvc.perform(post("/api/bookings").contentType(MediaType.APPLICATION_JSON).content("{khong phai json"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("BAD_REQUEST"));
        mvc.perform(post("/api/bookings").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"customerId\":1,\"showtimeId\":1,\"quantity\":\"abc\"}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void khachHoacSuatChieuKhongTonTai_404() throws Exception {
        long khach = taoKhachHang("STANDARD");
        long suat = taoSuatChieu(80_000, 10);

        dat(9_999_999, suat, 1).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error").value("NOT_FOUND"));
        dat(khach, 9_999_999, 1).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error").value("NOT_FOUND"));
        assertThat(soGheCon(suat)).isEqualTo(10);
    }

    @Test
    void khongDuGhe_409VaKhongDoiDuLieu() throws Exception {
        long khach = taoKhachHang("STANDARD");
        long suat = taoSuatChieu(80_000, 3);

        dat(khach, suat, 4).andExpect(status().isConflict())
                .andExpect(jsonPath("$.error").value("NOT_ENOUGH_SEATS"));

        assertThat(soGheCon(suat)).isEqualTo(3);
        assertThat(soDongVe(suat)).isZero();
    }

    @Test
    void datDungHetGheConLai_duocVaGheVeKhong() throws Exception {
        long khach = taoKhachHang("STANDARD");
        long suat = taoSuatChieu(80_000, 3);

        dat(khach, suat, 3).andExpect(status().isCreated());
        assertThat(soGheCon(suat)).isZero();
        dat(khach, suat, 1).andExpect(status().isConflict());
        kiemTraBaoToan(suat, 3);
    }

    // ---------- hoàn tác khi thanh toán lỗi ----------

    @Test
    void thanhToanBiTuChoi_402VaDuLieuDuocHoanTac() throws Exception {
        long khach = taoKhachHang("STANDARD");
        long suat = taoSuatChieu(250_000, 40);

        // 250.000 x 5 = 1.250.000 > hạn mức 1.000.000 -> cổng từ chối.
        // Lúc này ghế đã bị trừ và UPDATE đã gửi xuống DB, nên test chứng minh rollback thật sự.
        dat(khach, suat, 5).andExpect(status().isPaymentRequired())
                .andExpect(jsonPath("$.status").value(402))
                .andExpect(jsonPath("$.error").value("PAYMENT_FAILED"));

        assertThat(soGheCon(suat)).isEqualTo(40);
        assertThat(soDongVe(suat)).isZero();
        kiemTraBaoToan(suat, 40);

        // Sau lỗi, đặt hợp lệ trên cùng suất vẫn được (không bị kẹt khoá hay ghế).
        dat(khach, suat, 4).andExpect(status().isCreated());
        assertThat(soGheCon(suat)).isEqualTo(36);
    }

    // ---------- đồng thời ----------

    @Test
    void nhieuNguoiDatCungLuc_khongBanVuotGhe() throws Exception {
        long khach = taoKhachHang("STANDARD");
        long suat = taoSuatChieu(80_000, 10);

        List<Callable<Integer>> viec = new ArrayList<>();
        for (int i = 0; i < 30; i++) {
            viec.add(() -> datLayMaTrangThai(khach, suat, 1));
        }
        List<Integer> kq = chayDongThoi(viec);

        assertThat(dem(kq, 201)).isEqualTo(10);
        assertThat(dem(kq, 409)).isEqualTo(20);
        assertThat(soGheCon(suat)).isZero();
        kiemTraBaoToan(suat, 10);
    }

    @Test
    void datDongThoiVoiSoVeKhacNhau_chiTuChoiKhiThatSuHetGhe() throws Exception {
        long khach = taoKhachHang("STANDARD");
        long suat = taoSuatChieu(80_000, 10);

        // 5 request x 3 vé = 15 vé nhưng chỉ có 10 ghế: đúng 3 request thành công (9 ghế), còn 1 ghế.
        List<Callable<Integer>> viec = new ArrayList<>();
        for (int i = 0; i < 5; i++) {
            viec.add(() -> datLayMaTrangThai(khach, suat, 3));
        }
        List<Integer> kq = chayDongThoi(viec);

        assertThat(dem(kq, 201)).isEqualTo(3);
        assertThat(dem(kq, 409)).isEqualTo(2);
        assertThat(soGheCon(suat)).isEqualTo(1);
        kiemTraBaoToan(suat, 10);
    }

    @Test
    void datDongThoiLanRequestBiTuChoiThanhToan_maTraVeVaDuLieuDung() throws Exception {
        long khach = taoKhachHang("STANDARD");
        // 45 ghế: 10 request x 4 vé lấy 40 ghế, luôn còn >= 5 ghế nên request 5 vé
        // luôn qua bước kiểm tra ghế và bị cổng thanh toán từ chối (402), không bị 409.
        long suat = taoSuatChieu(250_000, 45);

        // 10 request 4 vé (1.000.000 đồng, không vượt hạn mức) và 10 request 5 vé (1.250.000, bị từ chối).
        // Request bị từ chối không được chiếm ghế hay làm request hợp lệ bị 409 oan.
        List<Callable<Integer>> viec = new ArrayList<>();
        for (int i = 0; i < 10; i++) {
            viec.add(() -> datLayMaTrangThai(khach, suat, 4));
            viec.add(() -> datLayMaTrangThai(khach, suat, 5));
        }
        List<Integer> kq = chayDongThoi(viec);

        assertThat(dem(kq, 201)).isEqualTo(10);
        assertThat(dem(kq, 402)).isEqualTo(10);
        assertThat(dem(kq, 409)).isZero();
        assertThat(soGheCon(suat)).isEqualTo(5);
        kiemTraBaoToan(suat, 45);
    }

    // ---------- huỷ vé ----------

    @Test
    void huyVe_traGheVaHuyLan2LaInvalidState() throws Exception {
        long khach = taoKhachHang("STANDARD");
        long suat = taoSuatChieu(80_000, 10);

        String body = dat(khach, suat, 3).andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        long id = Long.parseLong(body.replaceAll(".*\"id\":(\\d+).*", "$1"));
        assertThat(soGheCon(suat)).isEqualTo(7);

        mvc.perform(post("/api/bookings/" + id + "/cancel"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(id))
                .andExpect(jsonPath("$.status").value("CANCELLED"));
        assertThat(soGheCon(suat)).isEqualTo(10);

        mvc.perform(post("/api/bookings/" + id + "/cancel"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error").value("INVALID_STATE"));
        assertThat(soGheCon(suat)).isEqualTo(10);

        mvc.perform(post("/api/bookings/9999999/cancel"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error").value("NOT_FOUND"));
    }

    @Test
    void nhieuLuongCungHuyMotVe_chiMotLanThanhCongVaGheTraMotLan() throws Exception {
        long khach = taoKhachHang("STANDARD");
        long suat = taoSuatChieu(80_000, 10);
        String body = dat(khach, suat, 4).andReturn().getResponse().getContentAsString();
        long id = Long.parseLong(body.replaceAll(".*\"id\":(\\d+).*", "$1"));

        List<Callable<Integer>> viec = new ArrayList<>();
        for (int i = 0; i < 5; i++) {
            viec.add(() -> mvc.perform(post("/api/bookings/" + id + "/cancel"))
                    .andReturn().getResponse().getStatus());
        }
        List<Integer> kq = chayDongThoi(viec);

        assertThat(dem(kq, 200)).isEqualTo(1);
        assertThat(dem(kq, 409)).isEqualTo(4);
        assertThat(soGheCon(suat)).isEqualTo(10);
        kiemTraBaoToan(suat, 10);
    }

    // ---------- ràng buộc trong CSDL ----------

    @Test
    void csdlKhongChoPhepGheAm() {
        long suat = taoSuatChieu(80_000, 5);
        assertThatThrownBy(() -> jdbc.update("UPDATE showtimes SET available_seats = -1 WHERE id = ?", suat))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThat(soGheCon(suat)).isEqualTo(5);
    }
}