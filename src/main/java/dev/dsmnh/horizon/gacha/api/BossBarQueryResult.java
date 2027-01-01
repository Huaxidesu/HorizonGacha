package dev.dsmnh.horizon.gacha.api;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public final class BossBarQueryResult {
    public final boolean ok;
    public final String errorCode, errorMessage;
    public final List<BossBarState> states;
    public BossBarQueryResult(boolean ok, String errorCode, String errorMessage, List<BossBarState> states) {
        this.ok=ok; this.errorCode=errorCode; this.errorMessage=errorMessage;
        this.states=Collections.unmodifiableList(new ArrayList<BossBarState>(states==null?Collections.<BossBarState>emptyList():states));
    }
}
