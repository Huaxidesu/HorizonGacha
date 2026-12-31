package dev.dsmnh.horizon.gacha.api;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** 直接赠抽结果。ok=false 时 requested/delivered/failed 均为 0。 */
public final class BonusDrawResult {
    public final boolean ok;
    public final String errorCode;
    public final String errorMessage;
    public final int requested;
    public final int delivered;
    public final int failed;
    public final List<DrawReceipt> receipts;

    public BonusDrawResult(boolean ok, String errorCode, String errorMessage, int requested, int delivered,
            int failed, List<DrawReceipt> receipts) {
        this.ok = ok;
        this.errorCode = errorCode;
        this.errorMessage = errorMessage;
        this.requested = requested;
        this.delivered = delivered;
        this.failed = failed;
        this.receipts = Collections.unmodifiableList(new ArrayList<DrawReceipt>(receipts == null ? Collections.<DrawReceipt>emptyList() : receipts));
    }

    public static BonusDrawResult rejected(String code, String message) {
        return new BonusDrawResult(false, code, message, 0, 0, 0, null);
    }
}
