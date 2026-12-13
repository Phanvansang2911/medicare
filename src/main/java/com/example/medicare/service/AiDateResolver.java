package com.example.medicare.service;
import java.text.Normalizer;
import java.time.LocalDate;
import java.time.DateTimeException;
import java.util.Locale;
import java.util.regex.Pattern;
public final class AiDateResolver {
    private static final Pattern ISO = Pattern.compile(
            "(?<!\\d)(\\d{4})-(\\d{2})-(\\d{2})(?!\\d)"
    );
    private static final Pattern VN = Pattern.compile(
            "(?<!\\d)(\\d{1,2})/(\\d{1,2})(?:/(\\d{4}))?(?![\\d/])"
    );
    private AiDateResolver() {}
    public static LocalDate resolve(
            String question,
            LocalDate today
    ) {
        var iso = ISO.matcher(question);
        if (iso.find()) {
            return LocalDate.of(
                    Integer.parseInt(iso.group(1)),
                    Integer.parseInt(iso.group(2)),
                    Integer.parseInt(iso.group(3))
            );
        }
        var vn = VN.matcher(question);
        if (vn.find()) {
            int day = Integer.parseInt(vn.group(1));
            int month = Integer.parseInt(vn.group(2));
            int year = vn.group(3) == null
                    ? today.getYear()
                    : Integer.parseInt(vn.group(3));
            LocalDate date = LocalDate.of(year, month, day);
            if (vn.group(3) == null && date.isBefore(today)) {
                date = LocalDate.of(year + 1, month, day);
            }
            return date;
        }
        String q = " " + Normalizer.normalize(
                        question.toLowerCase(Locale.ROOT),
                        Normalizer.Form.NFD
                )
                .replaceAll("\\p{M}+", "")
                .replace('\u0111', 'd')
                .replaceAll("[^a-z0-9\\s]", " ")
                .replaceAll("\\s+", " ")
                .trim() + " ";
        if (q.contains(" ngay kia ")) {
            return today.plusDays(2);
        }
        if (q.contains(" ngay mai ") || q.contains(" mai ")) {
            return today.plusDays(1);
        }
        if (q.contains(" hom nay ")) {
            return today;
        }
        return null;
    }
}