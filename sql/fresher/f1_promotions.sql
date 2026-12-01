-- F1. Lệnh CREATE TABLE promotions (xem đề). Chỉ tạo bảng promotions, không sửa bảng có sẵn.
CREATE TABLE IF NOT EXISTS promotions
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    code VARCHAR(20) NOT NULL UNIQUE,
    discount_percent INT NOT NULL + CHECK (BETWEEN 1 AND 50),
    movie_id BIGINT NULL + FOREIGN KEY REFERENCES movies(id),
    valid_from DATE NOT NULL, valid_to DATE NOT NULL + CHECK (valid_to >= valid_from),
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP;

