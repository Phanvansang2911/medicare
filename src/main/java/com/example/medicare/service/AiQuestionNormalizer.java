package com.example.medicare.service;
import java.text.Normalizer;
import java.util.Locale;
public final class AiQuestionNormalizer {
    private AiQuestionNormalizer() {}
    public static String normalize(String value) {
        if (value == null) {
            return "";
        }
        return Normalizer.normalize(
                    value.toLowerCase(Locale.ROOT),
                    Normalizer.Form.NFD
                )
                .replaceAll("\\p{M}+", "")
                .replace('\u0111', 'd')
                .replaceAll("[^a-z0-9\\s]", " ")
                .replaceAll("\\s+", " ")
                .trim();
    }
    public static boolean has(String question, String... phrases) {
        String padded = " " + normalize(question) + " ";
        for (String phrase : phrases) {
            if (padded.contains(" " + phrase + " ")) {
                return true;
            }
        }
        return false;
    }
    public static boolean isSpecialtyLookup(String question) {
        if (has(question,
                "nen kham",
                "trieu chung",
                "dau dau",
                "dau bung",
                "kho tho",
                "dau nguc",
                "bi benh",
                "tu van benh",
                "benh gi")) {
            return false;
        }
        return has(question,
                "co nhung khoa nao",
                "co nhung chuyen khoa nao",
                "co khoa nao",
                "co chuyen khoa nao",
                "co khoa gi",
                "co nhung khoa gi",
                "co chuyen khoa gi",
                "danh sach khoa",
                "danh sach chuyen khoa",
                "tra cuu khoa",
                "tra cuu chuyen khoa",
                "xem chuyen khoa",
                "xem cac khoa",
                "xem danh sach khoa",
                "bao nhieu khoa",
                "bao nhieu chuyen khoa",
                "cac chuyen khoa",
                "co chuyen khoa",
                "liet ke cac khoa",
                "liet ke chuyen khoa",
                "tat ca chuyen khoa")
                || normalize(question).matches(
                    "(khoa|chuyen khoa|cac khoa)"
                );
    }
    public static boolean isAssistantIntroduction(String question) {
        String q = normalize(question);
        return q.matches(
                "(ban|tro ly ai|chatbot) "
                + "(la ai|giup duoc gi|lam duoc gi|"
                + "co the giup.*|co the lam.*)"
        );
    }
}