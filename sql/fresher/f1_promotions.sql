-- F1. Lệnh CREATE TABLE promotions (xem đề). Chỉ tạo bảng promotions, không sửa bảng có sẵn.
CREATE TABLE IF NOT EXISTS promotions (
    id BIGINT NOT NULL AUTO_INCREMENT
    code VARCHAR(20)  NOT NULL,
    discount_percent INT NOT NULL,
    movie_id BIGINT NULL,
    valid_from DATE NOT NULL,
    valid_to DATE NOT NULL,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,

    CONSTRAINT pk_promotions PRIMARY KEY (id),
    CONSTRAINT uq_promotions_code UNIQUE (code),
    CONSTRAINT chk_promotions_discount
    CHECK (discount_percent BETWEEN 1 AND 50),
    CONSTRAINT chk_promotions_dates
    CHECK (valid_to >= valid_from),
    CONSTRAINT fk_promotions_movie
    FOREIGN KEY (movie_id) REFERENCES movies (id)
    );
