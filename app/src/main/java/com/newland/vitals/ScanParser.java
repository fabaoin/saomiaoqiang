package com.newland.vitals;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

public final class ScanParser {

    // Split by comma (EN/CN), tab, pipe, semicolon (EN/CN), or whitespace
    private static final Pattern DELIMITER_PATTERN = Pattern.compile("[,，\\t|;；\\s]+");

    private ScanParser() {
    }

    public static class ParseResult {
        public final String seqNo;
        public final String name;
        public final String gender;
        public final String age;
        public final boolean matchedFourFields;

        public ParseResult(String seqNo, String name, String gender, String age,
                           boolean matchedFourFields) {
            this.seqNo = seqNo;
            this.name = name;
            this.gender = gender;
            this.age = age;
            this.matchedFourFields = matchedFourFields;
        }
    }

    public static ParseResult parse(String rawText) {
        if (rawText == null) {
            return new ParseResult("", "", "", "", false);
        }
        String trimmed = rawText.trim();
        if (trimmed.isEmpty()) {
            return new ParseResult("", "", "", "", false);
        }

        String[] rawParts = DELIMITER_PATTERN.split(trimmed);
        List<String> parts = new ArrayList<>();
        for (String p : rawParts) {
            String item = p.trim();
            if (!item.isEmpty()) {
                parts.add(item);
            }
        }

        if (parts.size() >= 4) {
            return new ParseResult(
                    parts.get(0),
                    parts.get(1),
                    parts.get(2),
                    parts.get(3),
                    true
            );
        } else {
            return new ParseResult(trimmed, "", "", "", false);
        }
    }
}
