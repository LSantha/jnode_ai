import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.Locale;

/**
 * Exercises the imported java.time core plus the locale/provider stack it
 * depends on: value types, parsing/formatting, zone ids, durations and
 * locale tags.
 */
public class TimeProbe {
    public static void main(String[] args) {
        LocalDate d = LocalDate.of(2026, 12, 23);
        System.out.println("DATE=" + d); System.out.flush();

        LocalDateTime dt = d.atTime(18, 45, 30);
        System.out.println("DATETIME=" + dt); System.out.flush();

        ZonedDateTime z = dt.atZone(ZoneId.of("UTC"));
        System.out.println("ZONED=" + z.toInstant()); System.out.flush();

        DateTimeFormatter f = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm", Locale.ENGLISH);
        System.out.println("FORMAT=" + dt.format(f)); System.out.flush();

        LocalDate parsed = LocalDate.parse("2024-02-29");
        System.out.println("PARSE=" + parsed); System.out.flush();

        Duration dur = Duration.ofMinutes(90);
        System.out.println("DURATION=" + dur.toMinutes()); System.out.flush();

        long days = ChronoUnit.DAYS.between(LocalDate.of(2026, 1, 1), d);
        System.out.println("DAYS=" + days); System.out.flush();

        System.out.println("TZ=" + ZoneId.getAvailableZoneIds().contains("Europe/Budapest"));
        System.out.flush();

        System.out.println("LOCALE=" + Locale.forLanguageTag("hu-HU"));
        System.out.flush();

        System.out.println("TIME-DONE"); System.out.flush();
    }
}
