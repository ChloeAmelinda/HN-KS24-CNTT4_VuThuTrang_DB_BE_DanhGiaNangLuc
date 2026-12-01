# Bài làm CinemaBox – Database + Backend

Họ tên: Vũ Thu Trang 
Mã sinh viên:PTIT-HN-198
Lớp:CNTT4

## Pha 1 (không dùng AI)

Tự đánh dấu phần đã xong trước mốc 1 (chỉ để GV tham khảo, không thay cho kết quả chấm):

- [x ] I1  - [x ] I2  - [x ] I3  - [x ] Endpoint GET /api/bookings/{id}
- [ x] F1  - [x ] F2  - [ x] F3  - [x ] API khách hàng (tạo, xem, danh sách, validate, lỗi)

Ghi chú (nếu có):

## Pha 2 (được dùng AI)

### Cách bạn chống bán vượt số ghế khi nhiều người đặt cùng lúc

Mỗi yêu cầu đặt vé mở một giao dịch và lấy khóa ghi (`PESSIMISTIC_WRITE`) trên dòng suất chiếu trước khi đọc số ghế còn lại. Yêu cầu khác đặt hoặc hủy vé cùng suất chiếu phải đợi khóa được giải phóng rồi mới đọc số ghế, nên chỉ trả `409 NOT_ENOUGH_SEATS` khi số ghế tại thời điểm kiểm tra thực sự thấp hơn yêu cầu. Khóa được giữ trong lúc gọi cổng thanh toán (khoảng 80 ms), vì kết quả thanh toán quyết định giao dịch giữ hay trả lại phần ghế đang đặt. Test đồng thời kiểm tra mã HTTP và truy vấn trực tiếp H2 để đối chiếu số ghế ban đầu với số ghế còn lại cộng tổng số vé `CONFIRMED` bán thêm. Ràng buộc `CHECK (available_seats >= 0)` bảo vệ số ghế ngay ở tầng cơ sở dữ liệu.

### Cách bạn hoàn tác khi thanh toán lỗi

Service cập nhật số ghế trên thực thể đang được quản lý trong giao dịch, rồi gọi `PaymentGateway.charge`. Khi cổng ném `PaymentFailedException`, ngoại lệ đi ra khỏi phương thức `@Transactional` để Spring rollback và nhả khóa. API chuyển ngoại lệ thành `402 PAYMENT_FAILED` sau khi giao dịch kết thúc. Bản ghi `CONFIRMED` chỉ được tạo khi cổng thanh toán đã trả mã giao dịch, nên lần gọi bị từ chối không để lại bản ghi vé và số ghế vẫn như trước.

### Test bạn đã viết (tên lớp, tên test, mỗi test kiểm tra điều gì)

Các test JUnit 5 trong `BookingApiTest` gọi API qua MockMvc, dùng H2 và `FakePaymentGateway` của dự án.

| Test | Kiểm tra |
|---|---|
| `confirmsBookingAtPaymentLimit` | Trả 201 tại đúng hạn mức 1.000.000 đồng, đủ trường phản hồi, mã thanh toán khớp bản ghi và số ghế giảm đúng. |
| `goldDiscountRoundsDown` | Giảm giá 15% cho khách GOLD và làm tròn xuống khi số tiền có phần lẻ. |
| `rejectsInvalidInput` | Thiếu trường, số lượng ngoài khoảng hoặc sai kiểu, JSON hỏng hoặc thân yêu cầu trống đều trả 400 và giữ nguyên dữ liệu ghế. |
| `returnsNotFoundWhenCustomerOrShowtimeIsMissing` | Khách hàng hoặc suất chiếu không tồn tại trả 404. |
| `paymentFailureRollsBackBookingAndSeats` | Thanh toán bị từ chối trả 402, giữ nguyên ghế, không có bản ghi vé mới và yêu cầu tiếp theo vẫn đặt được. |
| `concurrentBookingsOnlySellAvailableSeats` | 12 yêu cầu tranh 5 ghế, đúng 5 yêu cầu thành công và 7 yêu cầu nhận 409, dữ liệu sau cùng khớp số vé bán. |
| `concurrentPaymentFailuresLeaveSeatsForSuccessfulBookings` | 8 yêu cầu đồng thời, 4 yêu cầu hợp lệ thanh toán thành công, 4 yêu cầu vượt hạn mức nhận 402, ghế chỉ giảm theo vé thành công. Cả 4 yêu cầu vượt hạn mức đều có đủ ghế ở mọi thứ tự xử lý của test. |
| `concurrentCancellationReturnsSeatsOnlyOnce` | Hai yêu cầu hủy cùng vé nhận một 200 và một 409, ghế chỉ được trả một lần, hủy vé không tồn tại trả 404. |
| `databaseRejectsNegativeSeats` | Câu lệnh SQL ghi số ghế âm bị H2 từ chối. |

Kết quả kiểm chứng trên máy làm bài gồm 21 lượt JUnit 5 đều đạt, với 19 lượt của `BookingApiTest` và 2 lượt của `TuKiemTraTest`. Lần chạy dùng Maven offline với cấu hình tạm trỏ vào mã nguồn, tài nguyên và cùng bộ phụ thuộc Spring Boot 3.3.5 của dự án. Gradle Wrapper chưa chạy đến bước test vì quá thời gian chờ khi tải bản phân phối Gradle 8.14.3.

### Nhật ký dùng AI

| # | Bạn hỏi AI điều gì | AI gợi ý gì | Bạn giữ / sửa / bỏ, vì sao |
|---|---|---|---|
| 1 | Triển khai API đặt vé đúng cả khi nhiều người đặt cùng một suất. | Khóa dòng suất chiếu từ lúc kiểm tra số ghế đến lúc commit hoặc rollback. | Giữ cách này vì các yêu cầu cùng suất đọc được số ghế sau giao dịch trước. Kiểm chứng bằng test 12 yêu cầu tranh 5 ghế, so sánh số mã 201/409 với dữ liệu H2. |
| 2 | Giữ nguyên dữ liệu khi cổng thanh toán từ chối. | Đặt cập nhật ghế và lưu vé trong cùng giao dịch, để lỗi thanh toán truyền ra khỏi service. | Giữ cách này vì Spring tự rollback với ngoại lệ của cổng giả lập. Test gọi thật cổng giả lập, truy vấn số ghế và đếm bản ghi vé sau lỗi 402. |
| 3 | Làm phần nâng cao và tự kiểm chứng. | Khóa bản ghi vé trước khi hủy, dùng lại khóa suất chiếu khi trả ghế và thêm ràng buộc số ghế trong SQL. | Giữ cả hai khóa vì hai yêu cầu có thể hủy cùng vé hoặc đặt và hủy trên cùng suất. Kiểm tra hủy đồng thời qua API và thử ghi số ghế âm trực tiếp vào H2. |
