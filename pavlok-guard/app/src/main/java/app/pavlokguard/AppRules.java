package app.pavlokguard;

import java.util.Arrays;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.regex.Pattern;

/** Decides which apps are essential. No Android classes, so it's unit-tested; {@link Apps} does the blocking. */
final class AppRules {
    static final class Info {
        final String pkg;
        /** Came with the phone. */
        final boolean system;
        /** Below 10000, an app is part of Android itself. */
        final int appId;
        final boolean icon;
        /** Offers to open web pages, videos, music or pictures, or to take them. */
        final boolean opensMedia;

        Info(String pkg, boolean system, int appId, boolean icon, boolean opensMedia) {
            this.pkg = pkg;
            this.system = system;
            this.appId = appId;
            this.icon = icon;
            this.opensMedia = opensMedia;
        }
    }

    /** Parts of Android, Google Play services and One UI that may have an icon but that the phone needs. */
    private static final Pattern CORE = Pattern.compile("android"
            + "|com\\.android\\.(settings|systemui|phone|shell|stk|bluetooth|nfc|keychain|certinstaller|webview"
            + "|packageinstaller|permissioncontroller|managedprovisioning|emergency|server\\..*)"
            + "|com\\.google\\.android\\.(gms|gsf|webview|packageinstaller|permissioncontroller|setupwizard)"
            + "|com\\.samsung\\.android\\.(lool|incallui|app\\.telephonyui)|com\\.sec\\.android\\.app\\.safetyassurance"
            + "|.*\\.providers\\.(media|downloads|contacts|telephony|calendar)(\\.module)?"
            + "|.*(cellbroadcast|emergency|SecSetupWizard).*");

    /** Feeds, shops, searches and the like that can work without an icon of their own. */
    private static final Set<String> NO_ICON = new HashSet<>(Arrays.asList(
            "com.google.android.googlequicksearchbox", "com.android.vending", "com.android.chrome",
            "com.sec.android.app.samsungapps", "com.samsung.android.app.spage", "com.samsung.android.app.galaxyfinder",
            "com.samsung.android.video", "com.samsung.android.bixby.agent", "com.samsung.android.arzone",
            "com.samsung.android.game.gamehome", "com.samsung.android.game.gametools", "com.samsung.android.themestore",
            "com.samsung.android.app.sbrowseredge", "com.facebook.appmanager", "com.facebook.services",
            "com.facebook.system", "com.netflix.partner.activation"));

    /** Where an app is installed from. Usable while installs are allowed, blocked otherwise. */
    static final Set<String> INSTALLERS = new HashSet<>(Arrays.asList("com.android.vending",
            "com.sec.android.app.samsungapps", "com.sec.android.app.myfiles", "com.android.documentsui",
            "com.google.android.documentsui"));
    /** Android's own install screens, which those stores and file managers open. */
    static final Set<String> INSTALL_SCREENS = new HashSet<>(Arrays.asList("com.android.packageinstaller",
            "com.google.android.packageinstaller"));

    private AppRules() {}

    /** Whether the phone could stop working without this app. {@code keep}: this app, home screen, keyboard, phone app. */
    static boolean vital(Info a, Set<String> keep) {
        if (a.appId < 10_000) return true;
        // Before the keep list: Google's search app also counts as a keyboard, for its voice typing.
        if (NO_ICON.contains(a.pkg)) return false;
        return keep.contains(a.pkg) || a.system && CORE.matcher(a.pkg).matches();
    }

    /** Whether app blocking covers this app. {@code extra}: apps without an icon that the user added. */
    static boolean blockable(Info a, Set<String> keep, Collection<String> extra) {
        return !vital(a, keep) && (!a.system || a.icon || a.opensMedia || NO_ICON.contains(a.pkg) || extra.contains(a.pkg));
    }

    /** The apps allowed out of the box, with the user's own additions and removals. */
    static Set<String> allowed(Collection<String> standard, Collection<String> added, Collection<String> removed) {
        Set<String> s = new LinkedHashSet<>(standard);
        s.removeAll(removed);
        s.addAll(added);
        return s;
    }

    static boolean blockNow(Info a, Set<String> keep, Collection<String> extra, Set<String> allowed, boolean installsOpen) {
        return blockable(a, keep, extra) && !allowed.contains(a.pkg) && !(installsOpen && INSTALLERS.contains(a.pkg));
    }
}
