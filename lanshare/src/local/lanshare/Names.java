package local.lanshare;

import java.nio.charset.StandardCharsets;

/** Cleans names sent by other phones. */
final class Names {
    private Names() { }

    /** One line without control or text direction characters. */
    static String display(String text) {
        StringBuilder out = new StringBuilder();
        text.codePoints().filter(c -> {
            int type = Character.getType(c);
            return type != Character.CONTROL && type != Character.FORMAT && type != Character.SURROGATE
                    && type != Character.LINE_SEPARATOR && type != Character.PARAGRAPH_SEPARATOR;
        }).forEach(out::appendCodePoint);
        return cut(out.toString().trim(), 200);
    }

    /** A plain file name: no folders, not hidden, short enough for the file system. */
    static String file(String text) {
        String name = display(text.replaceAll("[/\\\\:*?\"<>|]", "_")).replaceAll("^[. ]+", "");
        if (name.isEmpty()) return "file";
        int dot = name.lastIndexOf('.');
        String end = dot > 0 && name.length() - dot <= 12 ? name.substring(dot) : "";
        return cut(name.substring(0, name.length() - end.length()), 160) + end;
    }

    /** At most this many UTF-8 bytes, without splitting a character. */
    static String cut(String text, int bytes) {
        while (text.getBytes(StandardCharsets.UTF_8).length > bytes) {
            text = text.substring(0, text.offsetByCodePoints(text.length(), -1));
        }
        return text;
    }
}
