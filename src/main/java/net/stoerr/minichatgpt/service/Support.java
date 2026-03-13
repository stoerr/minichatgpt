package net.stoerr.minichatgpt.service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;

/**
 * Utility methods shared across the service layer.
 */
public final class Support {

    private Support() {
    }

    public static Instant now() {
        return Instant.now();
    }

    public static String uuid() {
        return UUID.randomUUID().toString().replace("-", "");
    }

    public static String currentDateTimeString() {
        return ZonedDateTime.now(ZoneId.systemDefault()).truncatedTo(ChronoUnit.MINUTES).toOffsetDateTime().toString();
    }

    public static double norm(List<Double> embedding) {
        double sum = 0.0;
        for (Double value : embedding) {
            double v = value == null ? 0.0 : value;
            sum += v * v;
        }
        double norm = Math.sqrt(sum);
        return norm == 0.0 ? 1e-8 : norm;
    }

    public static String md5Hex(byte[] content) {
        try {
            MessageDigest digest = MessageDigest.getInstance("MD5");
            byte[] bytes = digest.digest(content);
            StringBuilder builder = new StringBuilder();
            for (byte value : bytes) {
                builder.append(String.format("%02x", value));
            }
            return builder.toString();
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException(exception);
        }
    }

    public static boolean constantEquals(String left, String right) {
        if (left == null || right == null) {
            return false;
        }
        return MessageDigest.isEqual(left.getBytes(StandardCharsets.UTF_8), right.getBytes(StandardCharsets.UTF_8));
    }
}
