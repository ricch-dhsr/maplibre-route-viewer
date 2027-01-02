package com.orangeoil.importtest;

import java.util.Locale;
import java.util.regex.Pattern;

final class AutoOpenRules {
    static final String GMAIL = "com.google.android.gm";
    static final String COMPLETE_CHANNEL = "^nc_~_z_attachment_completed_downloads";

    static boolean eligible(String source, String channel, String title,
                            boolean ongoing, boolean summary, boolean indeterminate,
                            int progress, int max, String creator, boolean activity, boolean immutable) {
        return GMAIL.equals(source) && COMPLETE_CHANNEL.equals(channel)
            && validFilename(title) && !ongoing && !summary && !indeterminate
            && (max <= 0 || progress >= max)
            && GMAIL.equals(creator) && activity && immutable;
    }
    static boolean validFilename(String name) {
        if(name == null || name.length() < 7 || name.length() > 255 || !name.equals(name.trim())
            || name.contains("/") || name.contains("\\") || name.chars().anyMatch(Character::isISOControl)) return false;
        String lower=name.toLowerCase(Locale.ROOT);
        return (lower.endsWith(".oilroute") && name.length()>9) || (lower.endsWith(".oildb") && name.length()>6);
    }
    static boolean sameAttachment(String expected,String actual) {
        if(!validFilename(expected) || !validFilename(actual)) return false;
        if(expected.equals(actual)) return true;
        // Android download provider can append a duplicate-file suffix to the filename.
        int dot=expected.lastIndexOf('.');
        String pattern=Pattern.quote(expected.substring(0,dot))+" \\([0-9]+\\)"+Pattern.quote(expected.substring(dot));
        return actual.matches(pattern);
    }
}
