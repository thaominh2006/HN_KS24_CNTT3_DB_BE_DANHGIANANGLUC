package vn.rikkei.cinemabox;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.sql.PreparedStatement;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.test.web.servlet.MockMvc;

/** Test GET /api/bookings/{id}. */
@SpringBootTest
@AutoConfigureMockMvc
class ChiTietVeTest {

    @Autowired
    private MockMvc mvc;

    @Autowired
    private JdbcTemplate jdbc;

    private long chen(String sql, Object... tham) {
        KeyHolder kh = new GeneratedKeyHolder();
        jdbc.update(con -> {
            PreparedStatement ps = con.prepareStatement(sql, new String[] {"ID"});
            for (int i = 0; i < tham.length; i++) {
                ps.setObject(i + 1, tham[i]);
            }
            return ps;
        }, kh);
        return kh.getKey().longValue();
    }

    private long taoVe(String trangThai, String maThanhToan) {
        long khach = chen("INSERT INTO customers (full_name, email, member_level) VALUES (?, ?, 'STANDARD')",
                "Nguyễn Văn Thử", UUID.randomUUID() + "@test.local");
        long suat = chen("INSERT INTO showtimes (movie_id, room_id, start_time, price, available_seats) "
                + "VALUES ((SELECT MIN(id) FROM movies), (SELECT MIN(id) FROM rooms), "
                + "'2026-12-20 19:00:00', 90000, 10)");
        return chen("INSERT INTO bookings (customer_id, showtime_id, quantity, total_amount, status, payment_ref) "
                + "VALUES (?, ?, 2, 180000, ?, ?)", khach, suat, trangThai, maThanhToan);
    }

    @Test
    void xemChiTietVe_dungBayTruongVaDinhDangGio() throws Exception {
        long id = taoVe("CONFIRMED", "PAY-TEST-1");
        String tenPhim = jdbc.queryForObject(
                "SELECT title FROM movies WHERE id = (SELECT MIN(id) FROM movies)", String.class);

        mvc.perform(get("/api/bookings/" + id))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(id))
                .andExpect(jsonPath("$.customerName").value("Nguyễn Văn Thử"))
                .andExpect(jsonPath("$.movieTitle").value(tenPhim))
                .andExpect(jsonPath("$.startTime").value("2026-12-20T19:00:00"))
                .andExpect(jsonPath("$.quantity").value(2))
                .andExpect(jsonPath("$.totalAmount").value(180_000))
                .andExpect(jsonPath("$.status").value("CONFIRMED"))
                .andExpect(jsonPath("$.length()").value(7));
    }

    @Test
    void veDaHuyVanXemDuoc() throws Exception {
        long id = taoVe("CANCELLED", null);

        mvc.perform(get("/api/bookings/" + id))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CANCELLED"));
    }

    @Test
    void veKhongTonTai_404NotFoundDungDinhDangChung() throws Exception {
        mvc.perform(get("/api/bookings/9999999"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status").value(404))
                .andExpect(jsonPath("$.error").value("NOT_FOUND"))
                .andExpect(jsonPath("$.path").value("/api/bookings/9999999"));
    }

    @Test
    void idKhongPhaiSo_400KhongPhai500() throws Exception {
        mvc.perform(get("/api/bookings/abc"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("BAD_REQUEST"));
    }
}