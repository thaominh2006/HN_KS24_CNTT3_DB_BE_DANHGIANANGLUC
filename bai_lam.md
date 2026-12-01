# Bài làm CinemaBox – Database + Backend

Họ tên: Đỗ Thảo Minh
Mã sinh viên: B24DTCN140
Lớp: HN-KS24-CNTT#

## Pha 1 (không dùng AI)

Tự đánh dấu phần đã xong trước mốc 1 (chỉ để GV tham khảo, không thay cho kết quả chấm):

- [x] I1  - [x] I2  - [x] I3  - [ ] Endpoint GET /api/bookings/{id}
- [x] F1  - [ ] F2  - [ ] F3  - [x] API khách hàng (tạo, xem, danh sách, validate, lỗi)

Ghi chú (nếu có):

## Pha 2 (được dùng AI)

### Cách bạn chống bán vượt số ghế khi nhiều người đặt cùng lúc
Em dùng hai lớp khoá cho mỗi suất chiếu: một khoá trong JVM (ReentrantLock, lấy trước khi mở transaction)
để các request cùng suất xếp hàng mà không giữ kết nối DB, và SELECT ... FOR UPDATE trên dòng showtimes
trong transaction để vẫn đúng nếu chạy nhiều instance. Khoá được giữ suốt lúc gọi cổng thanh toán nên
việc kiểm tra ghế, trừ ghế và lưu vé là một khối. Em không chọn cách "giữ chỗ rồi mới thanh toán" vì
request sắp bị từ chối thanh toán vẫn chiếm ghế tạm thời và làm request hợp lệ bị 409 oan. Em kiểm chứng
bằng các test đồng thời: 30 luồng đặt 10 ghế (đúng 10 thành công), và 10 request hợp lệ lẫn 10 request bị
từ chối thanh toán trên suất 40 ghế (cả 10 hợp lệ đều đặt được, không có 409 oan). Mỗi test kiểm tra
ghế còn + vé CONFIRMED = ghế ban đầu và vé CONFIRMED nào cũng có payment_ref. Ngoài ra schema có CHECK
(available_seats >= 0) làm lớp chặn cuối trong CSDL.

(2–5 câu: chọn cách nào, vì sao, đã kiểm chứng bằng gì)

### Cách bạn hoàn tác khi thanh toán lỗi
Mọi thay đổi nằm trong một transaction: trừ ghế (UPDATE được gửi xuống DB ngay), sau đó gọi charge.
Nếu charge ném PaymentFailedException thì transaction rollback, ghế về như cũ và vé chưa hề được lưu
(vé chỉ được lưu sau khi có paymentRef). Handler trả 402 PAYMENT_FAILED. Hạn chế: PaymentGateway không
có hàm hoàn tiền, nên nếu charge thành công mà bước ghi DB sau đó lỗi thì khách đã bị trừ tiền; bước ghi
đó chỉ là một INSERT đơn giản nên rủi ro nhỏ, nhưng thực tế cần cơ chế hoàn tiền/đối soát.


### Test bạn đã viết (tên lớp, tên test, mỗi test kiểm tra điều gì)
Lớp DatVeTest:
- datVeThanhCong_tinhTienVaTruGhe: 201, đúng totalAmount, có paymentRef PAY-..., ghế bị trừ.
- khachGoldGiam15PhanTramVaLamTronXuong: GOLD giảm 15%, làm tròn xuống (99.999 -> 84.999).
- duLieuSai_400ValidationFailed: thiếu trường, quantity 0 và 9 -> 400 VALIDATION_FAILED, details đúng tên trường.
- jsonHongHoacQuantityKhongPhaiSo_400BadRequestKhong500: JSON hỏng hoặc sai kiểu -> 400, không 500.
- khachHoacSuatChieuKhongTonTai_404: khách/suất không tồn tại -> 404, dữ liệu không đổi.
- khongDuGhe_409VaKhongDoiDuLieu: 409 NOT_ENOUGH_SEATS, ghế và vé không đổi.
- datDungHetGheConLai_duocVaGheVeKhong: đặt đúng bằng số ghế còn thì được, ghế về 0.
- thanhToanBiTuChoi_402VaDuLieuDuocHoanTac: cổng từ chối -> 402, ghế giữ nguyên, không có vé; đặt hợp lệ sau đó vẫn được.
- nhieuNguoiDatCungLuc_khongBanVuotGhe: 30 luồng, 10 ghế -> đúng 10 thành công, ghế không âm.
- datDongThoiVoiSoVeKhacNhau_chiTuChoiKhiThatSuHetGhe: 5 request x 3 vé / 10 ghế -> đúng 3 thành công, còn 1 ghế.
- datDongThoiLanRequestBiTuChoiThanhToan_maTraVeVaDuLieuDung: lẫn request hợp lệ và bị từ chối; không có 409 oan.
- huyVe_traGheVaHuyLan2LaInvalidState: huỷ -> CANCELLED và trả ghế; huỷ lại -> 409 INVALID_STATE; vé lạ -> 404.
- nhieuLuongCungHuyMotVe_chiMotLanThanhCongVaGheTraMotLan: 5 luồng huỷ một vé -> 1 lần 200, 4 lần 409, trả ghế đúng một lần.
- csdlKhongChoPhepGheAm: UPDATE available_seats = -1 bị CSDL từ chối.
### Nhật ký dùng AI

| # | Bạn hỏi AI điều gì | AI gợi ý gì | Bạn giữ / sửa / bỏ, vì sao |
|---|---|---|---|
| 1 |  |  |  |
| 2 |  |  |  |
| 3 |  |  |  |
