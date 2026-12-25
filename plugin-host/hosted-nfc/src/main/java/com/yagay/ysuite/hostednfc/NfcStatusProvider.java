package com.yagay.ysuite.hostednfc;

import android.nfc.NfcAdapter;
import com.yagay.common.sdk.plugin.YManagedPage;
import com.yagay.common.sdk.plugin.YManagedPageProvider;
import java.util.List;

public final class NfcStatusProvider extends YManagedPageProvider {
    @Override protected boolean acceptsManager(String pkg) {
        return "com.yagay.YSuite.capabilitypilot".equals(pkg);
    }
    @Override protected YManagedPage readPage(String id) {
        var c = getContext();
        if (!"settings".equals(id) || c == null) return null;
        boolean zh = "zh".equals(c.getResources().getConfiguration().getLocales().get(0).getLanguage());
        String state;
        try {
            NfcAdapter adapter = NfcAdapter.getDefaultAdapter(c);
            if (adapter == null) state = zh ? "设备不支持" : "Not supported on this device";
            else if (adapter.isEnabled()) state = zh ? "已开启" : "On";
            else state = zh ? "已关闭" : "Off";
        } catch (RuntimeException unavailable) { state = zh ? "暂不可用" : "Temporarily unavailable"; }
        return new YManagedPage(id, zh ? "NFC 状态" : "NFC status",
                List.of(new YManagedPage.Field("state", "NFC", state, List.of())));
    }
}
