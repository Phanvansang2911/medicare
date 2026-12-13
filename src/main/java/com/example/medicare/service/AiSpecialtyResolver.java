package com.example.medicare.service;
import com.example.medicare.dto.SpecialtyResponse;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
public final class AiSpecialtyResolver {
    private AiSpecialtyResolver() {}
    public static SpecialtyResponse resolve(
            String question,
            List<SpecialtyResponse> specialties
    ) {
        String q = AiQuestionNormalizer.normalize(question);
        var matches = specialties.stream()
                .filter(SpecialtyResponse::active)
                .map(item -> new Match(item, score(q, item)))
                .filter(match -> match.score() > 0)
                .toList();
        // Do not silently select one of several specialties.
        if (matches.size() != 1) {
            return null;
        }
        return matches.get(0).specialty();
    }
    public static SpecialtyResponse resolveStandalone(
            String question,
            List<SpecialtyResponse> specialties
    ) {
        String q = AiQuestionNormalizer.normalize(question);
        if (q.isBlank()) {
            return null;
        }
        var matches = specialties.stream()
                .filter(SpecialtyResponse::active)
                .filter(item -> standaloneAliases(item.name())
                        .contains(q))
                .toList();
        return matches.size() == 1
                ? matches.get(0)
                : null;
    }
    private static Set<String> standaloneAliases(
            String name
    ) {
        Set<String> result = new LinkedHashSet<>(
                aliases(name)
        );
        String normalized =
                AiQuestionNormalizer.normalize(name);
        String shortName = normalized
                .replaceFirst("^(chuyen )?khoa ", "")
                .replaceFirst(" khoa$", "")
                .trim();
        if (!shortName.isBlank()) {
            result.add(shortName);
        }
        if ("noi tong quat".equals(shortName)) {
            result.add("noi");
        }
        return result;
    }    private static int score(
            String question,
            SpecialtyResponse specialty
    ) {
        return aliases(specialty.name())
                .stream()
                .filter(alias ->
                        AiQuestionNormalizer.has(question, alias))
                .mapToInt(String::length)
                .max()
                .orElse(0);
    }
    private static Set<String> aliases(String name) {
        String normalized =
                AiQuestionNormalizer.normalize(name);
        Set<String> result = new LinkedHashSet<>();
        if (normalized.isBlank()) {
            return result;
        }
        result.add(normalized);
        String shortName = normalized
                .replaceFirst("^(chuyen )?khoa ", "")
                .replaceFirst(" khoa$", "")
                .trim();
        if (!shortName.isBlank()) {
            result.add("khoa " + shortName);
            result.add(shortName + " khoa");
            result.add("chuyen khoa " + shortName);
            result.add("bac si " + shortName);
            if (shortName.contains(" ")) {
                result.add(shortName);
            }
        }
        switch (shortName) {
            case "noi tong quat" -> {
                result.add("khoa noi");
                result.add("noi khoa");
                result.add("bac si noi");
            }
            case "nhi" -> {
                result.add("bac si nhi");
                result.add("khoa tre em");
                result.add("kham nhi");
            }
            case "da lieu" -> {
                result.add("bac si da lieu");
            }
            case "tai mui hong" -> {
                result.add("tmh");
                result.add("khoa tmh");
            }
            default -> {
                // Use database names for new specialties.
            }
        }
        return result;
    }
    public static boolean hasExplicitSpecialty(
            String question
    ) {
        String q = AiQuestionNormalizer.normalize(question);
        if (AiQuestionNormalizer.has(q,
                "khoa do", "khoa nay",
                "khoa nao", "khoa gi",
                "bao nhieu khoa",
                "bao nhieu chuyen khoa",
                "cac khoa", "cac chuyen khoa",
                "danh sach khoa",
                "danh sach chuyen khoa",
                "tra cuu chuyen khoa",
                "tat ca chuyen khoa")) {
            return false;
        }
        return q.matches(
                ".*\\b(chuyen khoa|khoa) .+"
        );
    }
    private record Match(
            SpecialtyResponse specialty,
            int score
    ) {}
}