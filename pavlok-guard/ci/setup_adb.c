// Stand-in executable for setup.sh and setup.bat. No Android SDK or connected device.
#include <stdio.h>
#include <stdlib.h>
#include <string.h>

static int fail(void) {
    FILE *flag = fopen("injected.txt", "w");
    if (!flag) return 2;
    fputs(getenv("SETUP_SCENARIO"), flag);
    fclose(flag);
    return 1;
}

int main(int argc, char **argv) {
    const char *scenario = getenv("SETUP_SCENARIO");
    FILE *log = fopen("calls.txt", "a");
    if (!log || !scenario || argc < 2) return 2;
    for (int i = 1; i < argc; ++i) fprintf(log, "%s%s", i == 1 ? "" : "\t", argv[i]);
    fputc('\n', log);
    fclose(log);
    if (!strcmp(argv[1], "get-state")) {
        if (!strcmp(scenario, "offline")) return fail();
        puts("device");
    } else if (!strcmp(argv[1], "install")) {
        if (!strcmp(scenario, "install")) return fail();
        puts("Success");
    } else if (argc >= 4 && !strcmp(argv[1], "shell")) {
        if (!strcmp(argv[2], "getprop")) puts("33");
        else if (!strcmp(argv[3], "list")) puts("package:app.pavlokguard\npackage:other.pavlok");
        else if (!strcmp(argv[3], "device_policy")) {
            if (!strcmp(scenario, "existing")) puts("admin=ComponentInfo{app.pavlokguard/.AdminReceiver}");
        } else if (!strcmp(argv[2], "dpm")) {
            if (!strcmp(scenario, "owner")) { puts("Error: accounts present"); return fail(); }
            puts("Success: Device owner set");
        } else if (!strcmp(argv[3], "grant")) {
            if (!strcmp(scenario, "grant") && argc == 6 &&
                    !strcmp(argv[5], "android.permission.ACCESS_FINE_LOCATION")) return fail();
        } else if (!strcmp(argv[3], "deviceidle")) {
            if (!strcmp(scenario, "whitelist")) return fail();
        } else if (!strcmp(argv[3], "start")) {
            if (!strcmp(scenario, "start")) return fail();
        } else return 2;
    } else return 2;
    return 0;
}
