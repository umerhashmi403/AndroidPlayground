package app.pavlokguard;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

public class AppRulesTest {
    private static final Set<String> KEEP = new HashSet<>(Arrays.asList("app.pavlokguard", "com.samsung.android.dialer",
            "com.sec.android.app.launcher", "com.samsung.android.honeyboard", "com.google.android.googlequicksearchbox"));
    private static final Set<String> NONE = Collections.emptySet();

    private static AppRules.Info builtIn(String p, boolean icon, boolean media) { return new AppRules.Info(p, true, 10_100, icon, media); }
    private static AppRules.Info added(String p) { return new AppRules.Info(p, false, 10_200, false, false); }

    @Test public void distractionsAreBlocked() {
        for (String p : new String[] {"com.android.chrome", "com.sec.android.app.sbrowser", "com.google.android.youtube",
                "com.sec.android.gallery3d", "com.sec.android.app.camera", "com.android.vending"}) {
            assertTrue(p, AppRules.blockable(builtIn(p, true, false), KEEP));
        }
        assertTrue("a viewer without an icon", AppRules.blockable(builtIn("com.vendor.player", false, true), KEEP));
        assertTrue("a feed without an icon", AppRules.blockable(builtIn("com.samsung.android.app.spage", false, false), KEEP));
        assertTrue("anything installed later", AppRules.blockable(added("com.some.game"), KEEP));
    }

    @Test public void googleSearchIsBlockedThoughItOffersVoiceTyping() {
        assertTrue(AppRules.blockable(builtIn("com.google.android.googlequicksearchbox", true, true), KEEP));
    }

    @Test public void thePhoneKeepsWorking() {
        for (String p : new String[] {"app.pavlokguard", "com.samsung.android.dialer", "com.sec.android.app.launcher",
                "com.samsung.android.honeyboard", "com.google.android.gms", "com.android.systemui",
                "com.google.android.providers.media.module", "com.android.providers.downloads",
                "com.google.android.cellbroadcastreceiver", "com.sec.android.app.safetyassurance",
                "com.google.android.permissioncontroller"}) {
            assertFalse(p, AppRules.blockable(builtIn(p, true, true), KEEP));
        }
        assertFalse("part of Android", AppRules.blockable(new AppRules.Info("com.android.settings", true, 1000, true, true), KEEP));
        assertFalse("a service without an icon", AppRules.blockable(builtIn("com.vendor.modem", false, false), KEEP));
    }

    @Test public void lookalikesOfCoreAppsAreBlocked() {
        assertTrue(AppRules.blockable(added("com.evil.emergency"), KEEP));
    }

    @Test public void ticksAndUnticksChangeTheStandardList() {
        List<String> standard = Arrays.asList("clock", "contacts");
        assertEquals(new HashSet<>(Arrays.asList("contacts", "maps")),
                AppRules.allowed(standard, Collections.singletonList("maps"), Collections.singletonList("clock")));
        Cfg g = new Cfg();
        Apps.allow(g, "clock", false);
        Apps.allow(g, "clock", true);
        assertTrue(AppRules.allowed(standard, g.appsAllowed, g.appsRemoved).contains("clock"));
        assertTrue(g.appsRemoved.isEmpty());
    }

    @Test public void storesOpenOnlyWhileInstallingIsAllowed() {
        AppRules.Info play = builtIn("com.android.vending", true, false), chrome = builtIn("com.android.chrome", true, true);
        assertTrue(AppRules.blockNow(play, KEEP, NONE, false));
        assertFalse(AppRules.blockNow(play, KEEP, NONE, true));
        assertTrue(AppRules.blockNow(chrome, KEEP, NONE, true));
        assertFalse(AppRules.blockNow(chrome, KEEP, Collections.singleton("com.android.chrome"), false));
    }

    @Test public void settingsSurviveSavingAndOldOnesStartBlocked() throws Exception {
        Cfg g = new Cfg();
        g.blockApps = false;
        Apps.allow(g, "a.b", true);
        Apps.allow(g, "c.d", false);
        Cfg back = Cfg.fromJson(g.toJson());
        assertFalse(back.blockApps);
        assertEquals(g.appsAllowed, back.appsAllowed);
        assertEquals(g.appsRemoved, back.appsRemoved);
        assertTrue(Cfg.fromJson("{\"beeps\":10}").blockApps);
    }
}
