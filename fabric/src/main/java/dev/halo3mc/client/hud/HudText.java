package dev.halo3mc.client.hud;

import java.util.List;
import java.util.Locale;

/** Numbers written the way Halo's HUD writes them. */
final class HudText {
    private HudText() {
    }

    /** Lines whose words are not the file's: the name of the game, the time that is left. */
    static final java.util.Map<String, String> SAID = new java.util.HashMap<>();

    /**
     * @param how    the widget's flags
     * @param input  which of its lines it is; what is not a number is one of Halo's own words
     * @param moment whether it shows for a moment only, as something gained does
     */
    static String number(List<String> how, String input, float value, boolean moment) {
        if (!how.contains("string_is_a_number")) {
            String said = SAID.get(input);
            if (said != null) {
                return said;
            }
            HudFile file = HudFile.get();
            return file == null ? "" : file.words.getOrDefault(input, "");
        }
        int places = how.contains("decimal_1_digit") ? 1 : how.contains("decimal_2_digits") ? 2 : how.contains("decimal_3_digits") ? 3
                : how.contains("decimal_5_digits") ? 1 : 0;
        String text;
        if (how.contains("format_as_time") || how.contains("format_as_hh_mm_ss_time")) {
            int seconds = Math.max(0, Math.round(value));
            text = seconds >= 3600 ? String.format(Locale.ROOT, "%d:%02d:%02d", seconds / 3600, seconds / 60 % 60, seconds % 60)
                    : String.format(Locale.ROOT, "%d:%02d", seconds / 60, seconds % 60);
        } else if (places > 0) {
            text = String.format(Locale.ROOT, "%." + places + "f", value);
        } else {
            int whole = Math.round(value);
            text = how.contains("force_2_digit_number") ? String.format(Locale.ROOT, "%02d", whole)
                    : how.contains("force_3_digit_number") ? String.format(Locale.ROOT, "%03d", whole) : Integer.toString(whole);
        }
        if (moment && how.contains("kudos")) {
            text = "+" + text;
        } else if (moment && how.contains("kudos_negative")) {
            text = "-" + text;
        }
        if (how.contains("postfix_m_for_meters")) {
            text += "m";
        }
        if (how.contains("postfix_x")) {
            text += "x";
        }
        return how.contains("wrap_with_brackets") ? "(" + text + ")" : text;
    }
}
