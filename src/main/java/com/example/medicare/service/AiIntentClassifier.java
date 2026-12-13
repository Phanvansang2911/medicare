package com.example.medicare.service;
import com.example.medicare.dto.AiIntent;
import org.springframework.stereotype.Component;
import java.text.Normalizer;
import java.util.Locale;
@Component
public class AiIntentClassifier {
    public AiIntent classify(String question) {
        String q = normalize(question);
        if (AiQuestionNormalizer.isAssistantIntroduction(question)) {
            return AiIntent.ABOUT_ASSISTANT;
        }
        if (AiQuestionNormalizer.has(question,
                "benh nhan khac",
                "tai khoan khac",
                "mat khau",
                "api key")) {
            return AiIntent.CLARIFICATION;
        }
        if (AiQuestionNormalizer.has(question,
                "huy lich", "huy hen")) {
            return AiIntent.CANCEL_GUIDE;
        }
        if (AiQuestionNormalizer.has(question,
                "doi lich", "doi gio kham", "doi ngay kham")) {
            return AiIntent.RESCHEDULE_GUIDE;
        }
        if (AiQuestionNormalizer.has(question,
                "nen kham khoa nao",
                "nen kham chuyen khoa nao",
                "nen di kham khoa nao",
                "nen di kham chuyen khoa nao",
                "nen den khoa nao",
                "nen kham bac si nao")) {
            return AiIntent.MEDICAL_RAG;
        }
        if (q.matches("^(danh sach |tim |xem |tra cuu )?bac si (chuyen )?khoa .+")
                || q.matches("^(danh sach |tim |xem |tra cuu )?bac si (thuoc|ben|o) .+")) {
            return AiIntent.LIVE_DATA;
        }
        if (q.matches("^(danh sach |tim |xem |tra cuu )?bac si( .*)?$")
                || AiQuestionNormalizer.has(question,
                    "con lich khong",
                    "co lich kham khong")) {
            if (!AiQuestionNormalizer.has(question,
                    "chua benh",
                    "dieu tri",
                    "trieu chung",
                    "chan doan",
                    "nen kham",
                    "ke don",
                    "tu van benh")) {
                return AiIntent.LIVE_DATA;
            }
        }
        if (AiQuestionNormalizer.isSpecialtyLookup(question)) {
            return AiIntent.LIVE_DATA;
        }
        if (q.isBlank()) {
            return AiIntent.CLARIFICATION;
        }
        if (q.matches("(xin chao|chao|chao ban|hello|hi|hey|alo|chao ai)")) {
            return AiIntent.GREETING;
        }
        if (q.matches("(cam on|cam on ban|thanks|thank you|ok|oke)")) {
            return AiIntent.THANKS;
        }
        if (has(q,
                "ban la ai",
                "ban giup duoc gi",
                "ban lam duoc gi",
                "ban co the giup gi",
                "ban co the lam gi",
                "ban co the giup toi nhu the nao",
                "chuc nang cua chatbot")) {
            return AiIntent.ABOUT_ASSISTANT;
        }
        if (has(q,
                "bao nhieu bac si",
                "co chuyen khoa",
                "con lich khong",
                "lich trong ngay kia",
                "khoa do co bac si nao",
                "khoa nay co bac si nao",
                "so luong bac si",
                "bao nhieu chuyen khoa",
                "he thong co bac si nao",
                "co bac si nao",
                "khoa nao",
                "bac si chuyen khoa",
                "co lich trong",
                "khung gio con trong",
                "gio trong",
                "lich kham hom nay",
                "lich kham ngay mai",
                "lich kham cua minh",
                "toi co bao nhieu lich",
                "toi co bao nhieu lich hen",
                "lich cua toi",
                "lich kham cua toi",
                "toi co lich",
                "toi da dat lich nao",
                "lich hen cua toi",
                "con lich trong",
                "con lich kham",
                "bac si nao con lich",
                "danh sach bac si",
                "co nhung bac si",
                "co nhung chuyen khoa",
                "danh sach chuyen khoa",
                "medicare co chuyen khoa nao")) {
            return AiIntent.LIVE_DATA;
        }
        if (has(q, "huy lich", "huy hen", "cancel appointment")) {
            return AiIntent.CANCEL_GUIDE;
        }
        if (has(q,
                "doi lich",
                "doi gio kham",
                "doi ngay kham",
                "reschedule appointment")) {
            return AiIntent.RESCHEDULE_GUIDE;
        }
        if (has(q,
                "dat truoc bao lau",
                "dat truoc may gio",
                "dat truoc bao nhieu",
                "dat lich truoc",
                "quy dinh dat lich",
                "gioi han dat lich",
                "dieu kien dat lich",
                "toi da bao nhieu lich")) {
            return AiIntent.BOOKING_RULES;
        }
        if (has(q,
                "trang thai lich",
                "lich cho xac nhan",
                "lich da xac nhan",
                "pending la gi",
                "confirmed la gi",
                "lich het han")) {
            return AiIntent.APPOINTMENT_STATUS;
        }
        if (has(q,
                "lich su kham",
                "lich su dat lich",
                "xem lai lich hen")) {
            return AiIntent.APPOINTMENT_HISTORY;
        }
        if (has(q,
                "cach dat lich",
                "huong dan dat lich",
                "muon dat lich",
                "dat lich nhu the nao",
                "dat lich the nao",
                "dat lich o dau",
                "quy trinh dat lich",
                "lam sao de dat lich")
                || q.matches("(dat lich|dat lich kham|booking)")) {
            return AiIntent.BOOKING_GUIDE;
        }
        if (has(q,
                "medicare la gi",
                "gioi thieu medicare",
                "chuc nang medicare",
                "he thong medicare",
                "su dung medicare")) {
            return AiIntent.SYSTEM_OVERVIEW;
        }
        if (q.length() < 3) {
            return AiIntent.CLARIFICATION;
        }
        return AiIntent.MEDICAL_RAG;
    }
    public boolean isContextFollowUp(String question) {
        String q = normalize(question);
        return q.matches(
                "(hom nay|ngay mai|ngay kia)( thi sao)?"
        )
                || q.matches(
                    "(co nhung bac si nao|co bac si nao)"
                )
                || has(q, "khoa do co bac si nao",
                    "khoa nay co bac si nao",
                    "ngay mai thi sao",
                    "hom nay thi sao",
                    "ngay kia thi sao");
    }
    private boolean has(String question, String... phrases) {
        String padded = " " + question + " ";
        for (String phrase : phrases) {
            if (padded.contains(" " + phrase + " ")) {
                return true;
            }
        }
        return false;
    }
    private String normalize(String value) {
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
}