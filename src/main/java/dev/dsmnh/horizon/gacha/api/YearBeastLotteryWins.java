package dev.dsmnh.horizon.gacha.api;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;

public final class YearBeastLotteryWins {
    public final UUID playerUuid;
    public final String playerName;
    public final List<YearBeastLotteryPrizeView> prizes;
    public YearBeastLotteryWins(UUID playerUuid, String playerName, List<YearBeastLotteryPrizeView> prizes) {
        this.playerUuid=playerUuid; this.playerName=playerName;
        this.prizes=Collections.unmodifiableList(new ArrayList<YearBeastLotteryPrizeView>(prizes==null?Collections.<YearBeastLotteryPrizeView>emptyList():prizes));
    }
    public int getPrizeCount() { return prizes.size(); }
}
