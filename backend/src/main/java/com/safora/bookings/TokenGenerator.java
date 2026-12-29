package com.safora.bookings;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.UUID;

/**
 * Generates atomic daily per-shop tokens (A-NN for ONLINE, W-NN for QR_WALK_IN and STAFF_WALK_IN),
 * resetting at midnight IST.
 */
@Service
public class TokenGenerator {

    public static final ZoneId IST = ZoneId.of("Asia/Kolkata");
    private final JdbcTemplate jdbcTemplate;

    public TokenGenerator(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @Transactional
    public GeneratedToken nextToken(UUID shopId, BookingSource source, Instant now) {
        LocalDate serviceDateIst = now.atZone(IST).toLocalDate();
        jdbcTemplate.update(
                "INSERT INTO shop_daily_counters (shop_id, service_date_ist, online_seq, walkin_seq) " +
                        "VALUES (?, ?, 0, 0) ON CONFLICT (shop_id, service_date_ist) DO NOTHING",
                shopId, serviceDateIst
        );

        String col = source == BookingSource.ONLINE ? "online_seq" : "walkin_seq";
        String prefix = source == BookingSource.ONLINE ? "A-" : "W-";
        Integer nextSeq = jdbcTemplate.queryForObject(
                "UPDATE shop_daily_counters SET " + col + " = " + col + " + 1, updated_at = now() " +
                        "WHERE shop_id = ? AND service_date_ist = ? RETURNING " + col,
                Integer.class, shopId, serviceDateIst
        );
        int seq = nextSeq == null ? 1 : nextSeq;
        return new GeneratedToken(String.format("%s%02d", prefix, seq), serviceDateIst);
    }

    public record GeneratedToken(String token, LocalDate dateIst) {
    }
}
