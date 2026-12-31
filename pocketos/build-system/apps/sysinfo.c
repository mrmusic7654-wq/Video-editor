/* sysinfo - print a friendly summary of the running PocketOS system */
#include <stdio.h>
#include <string.h>

static int readfile(const char *path, char *buf, size_t n)
{
    FILE *f = fopen(path, "r");
    if (!f)
        return -1;
    size_t r = fread(buf, 1, n - 1, f);
    fclose(f);
    buf[r] = '\0';
    return (int)r;
}

static void row(const char *tag, const char *val)
{
    printf("  %-16s %s\n", tag, val && *val ? val : "-");
}

int main(void)
{
    char buf[8192], host[128], up[64];
    char model[256] = "", total[64] = "", avail[64] = "";
    int cores = 0;
    double uptime = 0;

    printf("\n  ================= PocketOS system information =================\n\n");

    if (readfile("/proc/version", buf, sizeof buf) > 0) {
        buf[strcspn(buf, "\n")] = '\0';
        row("kernel", buf);
    }
    if (readfile("/proc/cpuinfo", buf, sizeof buf) > 0) {
        char *p = buf;
        while (p && *p) {
            char *nl = strchr(p, '\n');
            if (nl)
                *nl = '\0';
            if (!strncmp(p, "model name", 10)) {
                char *v = strchr(p, ':');
                if (v) {
                    while (*v == ':' || *v == ' ')
                        v++;
                    strncpy(model, v, sizeof model - 1);
                }
            } else if (!strncmp(p, "processor", 9)) {
                cores++;
            }
            p = nl ? nl + 1 : NULL;
        }
        row("cpu", model);
        snprintf(buf, sizeof buf, "%d", cores);
        row("cpus", buf);
    }
    if (readfile("/proc/meminfo", buf, sizeof buf) > 0) {
        char *p = buf;
        while (p && *p) {
            char *nl = strchr(p, '\n');
            if (nl)
                *nl = '\0';
            if (!strncmp(p, "MemTotal:", 9)) {
                strncpy(total, p + 9, sizeof total - 1);
            } else if (!strncmp(p, "MemAvailable:", 13)) {
                strncpy(avail, p + 13, sizeof avail - 1);
            }
            p = nl ? nl + 1 : NULL;
        }
        row("memory total", total);
        row("memory available", avail);
    }
    if (readfile("/proc/uptime", up, sizeof up) > 0 &&
        sscanf(up, "%lf", &uptime) == 1) {
        snprintf(buf, sizeof buf, "%d days %02d:%02d",
                 (int)(uptime / 86400), ((int)uptime / 3600) % 24,
                 ((int)uptime / 60) % 60);
        row("uptime", buf);
    }
    host[0] = '\0';
    readfile("/etc/hostname", host, sizeof host);
    host[strcspn(host, "\n")] = '\0';
    row("hostname", host);
    printf("\n");
    return 0;
}
