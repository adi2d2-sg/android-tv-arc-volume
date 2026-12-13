package local.arcvolume;

import java.util.regex.*;

/** Only accepts a received OSD-name report from CEC audio-system address 5. */
public final class CecReceiverName {
    private static final Pattern WIRE = Pattern.compile(
            "\\[R\\]\\s*:\\s*<Set Osd Name>\\s*5[0fF]:47:([0-9a-fA-F:]+)", Pattern.CASE_INSENSITIVE);
    public static String parse(String line) {
        Matcher match = WIRE.matcher(line);
        if (!match.find()) return null;
        String[] hex = match.group(1).split(":");
        if (hex.length == 0 || hex.length > 14) return null;
        StringBuilder name = new StringBuilder();
        for (String value : hex) {
            if (value.length() != 2) return null;
            int code = Integer.parseInt(value, 16);
            if (code < 32 || code > 126) return null;
            name.append((char)code);
        }
        String result = name.toString().trim();
        return result.isEmpty() ? null : result;
    }
}
