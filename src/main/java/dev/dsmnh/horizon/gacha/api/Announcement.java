package dev.dsmnh.horizon.gacha.api;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** 纯文本附属公告。title 可为 null；lines 为 1..8 行；suppressLocalBroadcast=true 时仅排队远端。 */
public final class Announcement {
    public final String title;
    public final List<String> lines;
    public final boolean suppressLocalBroadcast;

    public Announcement(String title, List<String> lines) {
        this(title, lines, false);
    }

    public Announcement(String title, List<String> lines, boolean suppressLocalBroadcast) {
        this.title = title;
        this.lines = Collections.unmodifiableList(new ArrayList<String>(lines == null ? Collections.<String>emptyList() : lines));
        this.suppressLocalBroadcast = suppressLocalBroadcast;
    }
}
