package vn.rikkei.cinemabox.booking;

import java.util.concurrent.locks.ReentrantLock;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import vn.rikkei.cinemabox.common.InvalidStateException;
import vn.rikkei.cinemabox.common.NotEnoughSeatsException;
import vn.rikkei.cinemabox.common.ResourceNotFoundException;
import vn.rikkei.cinemabox.customer.Customer;
import vn.rikkei.cinemabox.customer.CustomerRepository;
import vn.rikkei.cinemabox.payment.PaymentGateway;
import vn.rikkei.cinemabox.showtime.Showtime;
import vn.rikkei.cinemabox.showtime.ShowtimeRepository;

/**
 * Đặt và huỷ vé. Hai lớp bảo vệ cho cùng một suất chiếu:
 * 1) khoá JVM theo suất chiếu, lấy TRƯỚC khi mở transaction: các request cùng suất xếp hàng
 *    mà không giữ kết nối DB (không cạn pool, không dính LOCK_TIMEOUT của H2);
 * 2) SELECT ... FOR UPDATE trên dòng showtimes trong transaction: vẫn đúng khi chạy nhiều instance.
 * Khoá được giữ suốt lúc gọi cổng thanh toán, nên số ghế kiểm tra và số ghế trừ luôn là một.
 */
@Service
public class BookingService {

    private static final int STRIPES = 256;
    private static final String CONFIRMED = "CONFIRMED";
    private static final String CANCELLED = "CANCELLED";

    private final ReentrantLock[] locks = new ReentrantLock[STRIPES];
    private final TransactionTemplate tx;
    private final BookingRepository bookingRepository;
    private final CustomerRepository customerRepository;
    private final ShowtimeRepository showtimeRepository;
    private final PaymentGateway paymentGateway;

    public BookingService(PlatformTransactionManager txManager,
                          BookingRepository bookingRepository,
                          CustomerRepository customerRepository,
                          ShowtimeRepository showtimeRepository,
                          PaymentGateway paymentGateway) {
        this.tx = new TransactionTemplate(txManager);
        this.bookingRepository = bookingRepository;
        this.customerRepository = customerRepository;
        this.showtimeRepository = showtimeRepository;
        this.paymentGateway = paymentGateway;
        for (int i = 0; i < STRIPES; i++) {
            locks[i] = new ReentrantLock(true); // fair: request đến trước được xử lý trước
        }
    }

    private ReentrantLock lockFor(Long showtimeId) {
        return locks[Math.floorMod(showtimeId.hashCode(), STRIPES)];
    }

    /** Không đánh dấu @Transactional: khoá phải được lấy trước khi transaction bắt đầu. */
    public BookingResponse book(BookingRequest request) {
        ReentrantLock lock = lockFor(request.showtimeId());
        lock.lock();
        try {
            return tx.execute(status -> doBook(request));
        } finally {
            lock.unlock();
        }
    }

    private BookingResponse doBook(BookingRequest request) {
        Customer customer = customerRepository.findById(request.customerId())
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Không tìm thấy khách hàng id=" + request.customerId()));
        Showtime showtime = showtimeRepository.findByIdForUpdate(request.showtimeId())
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Không tìm thấy suất chiếu id=" + request.showtimeId()));

        int quantity = request.quantity();
        if (showtime.getAvailableSeats() < quantity) {
            throw new NotEnoughSeatsException("Suất chiếu id=" + showtime.getId() + " chỉ còn "
                    + showtime.getAvailableSeats() + " ghế, không đủ " + quantity + " vé");
        }

        long total = showtime.getPrice() * quantity;
        if ("GOLD".equals(customer.getMemberLevel())) {
            total = total * 85 / 100; // giảm 15%, chia nguyên nên làm tròn xuống tới đồng
        }

        // Trừ ghế và gửi UPDATE xuống DB TRƯỚC khi thanh toán. Nếu charge ném
        // PaymentFailedException thì transaction rollback và ghế trở lại như cũ.
        showtime.setAvailableSeats(showtime.getAvailableSeats() - quantity);
        showtimeRepository.saveAndFlush(showtime);

        String paymentRef = paymentGateway.charge(customer.getId(), total);

        Booking booking = new Booking();
        booking.setCustomer(customer);
        booking.setShowtime(showtime);
        booking.setQuantity(quantity);
        booking.setTotalAmount(total);
        booking.setStatus(CONFIRMED);
        booking.setPaymentRef(paymentRef);
        return BookingResponse.from(bookingRepository.save(booking));
    }

    /** Huỷ vé CONFIRMED: chuyển CANCELLED và trả ghế cho suất chiếu. */
    public BookingResponse cancel(Long bookingId) {
        Long showtimeId = bookingRepository.findShowtimeIdById(bookingId)
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy vé id=" + bookingId));
        ReentrantLock lock = lockFor(showtimeId);
        lock.lock();
        try {
            return tx.execute(status -> doCancel(bookingId, showtimeId));
        } finally {
            lock.unlock();
        }
    }

    private BookingResponse doCancel(Long bookingId, Long showtimeId) {
        // Thứ tự khoá giống đặt vé: suất chiếu trước, vé sau.
        Showtime showtime = showtimeRepository.findByIdForUpdate(showtimeId)
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy suất chiếu id=" + showtimeId));
        Booking booking = bookingRepository.findByIdForUpdate(bookingId)
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy vé id=" + bookingId));
        if (!CONFIRMED.equals(booking.getStatus())) {
            throw new InvalidStateException("Vé id=" + bookingId + " đang ở trạng thái "
                    + booking.getStatus() + ", chỉ huỷ được vé CONFIRMED");
        }
        booking.setStatus(CANCELLED);
        showtime.setAvailableSeats(showtime.getAvailableSeats() + booking.getQuantity());
        showtimeRepository.saveAndFlush(showtime);
        return BookingResponse.from(bookingRepository.saveAndFlush(booking));
    }
}