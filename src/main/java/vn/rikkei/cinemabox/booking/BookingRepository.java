package vn.rikkei.cinemabox.booking;

import jakarta.persistence.LockModeType;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface BookingRepository extends JpaRepository<Booking, Long> {

    /** Đọc vé kèm khoá ghi (SELECT ... FOR UPDATE), dùng khi huỷ vé. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select b from Booking b where b.id = :id")
    Optional<Booking> findByIdForUpdate(@Param("id") Long id);

    /** Lấy id suất chiếu của vé, để lấy khoá theo suất trước khi mở transaction. */
    @Query("select b.showtime.id from Booking b where b.id = :id")
    Optional<Long> findShowtimeIdById(@Param("id") Long id);

    /** Nạp sẵn khách, suất chiếu, phim bằng một câu truy vấn để đọc chi tiết vé. */
    @Query("select b from Booking b "
            + "join fetch b.customer "
            + "join fetch b.showtime s "
            + "join fetch s.movie "
            + "where b.id = :id")
    Optional<Booking> findDetailById(@Param("id") Long id);
}