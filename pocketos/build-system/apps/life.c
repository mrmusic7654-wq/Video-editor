/* life - Conway's Game of Life in your terminal (PocketOS) */
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <unistd.h>
#include <termios.h>
#include <sys/ioctl.h>
#include <sys/select.h>
#include <time.h>

static int W = 78, H = 22;
static char *cur, *next;

static int key(void)
{
    unsigned char c;
    fd_set fds;
    struct timeval tv = {0, 0};
    FD_ZERO(&fds);
    FD_SET(0, &fds);
    if (select(1, &fds, NULL, NULL, &tv) > 0 && read(0, &c, 1) == 1)
        return c;
    return -1;
}

static void randomize(void)
{
    int i, n = W * H;
    for (i = 0; i < n; i++)
        cur[i] = (rand() % 4) == 0;
}

static void resize(void)
{
    struct winsize ws;
    if (ioctl(0, TIOCGWINSZ, &ws) == 0 && ws.ws_col > 10 && ws.ws_row > 5) {
        W = ws.ws_col - 1;
        H = ws.ws_row - 2;
        if (W > 120) W = 120;
        if (H > 40) H = 40;
    }
}

static int neigh(int x, int y)
{
    int dx, dy, n = 0;
    for (dy = -1; dy <= 1; dy++)
        for (dx = -1; dx <= 1; dx++) {
            if (!dx && !dy)
                continue;
            int xx = (x + dx + W) % W;
            int yy = (y + dy + H) % H;
            n += cur[yy * W + xx];
        }
    return n;
}

static void step(void)
{
    int x, y;
    for (y = 0; y < H; y++)
        for (x = 0; x < W; x++) {
            int n = neigh(x, y);
            int alive = cur[y * W + x];
            next[y * W + x] = alive ? (n == 2 || n == 3) : (n == 3);
        }
    char *t = cur;
    cur = next;
    next = t;
}

static void draw(void)
{
    int x, y;
    printf("\033[H");
    printf("  Game of Life - space: pause  r: restart  q: quit\n\n");
    for (y = 0; y < H; y++) {
        for (x = 0; x < W; x++)
            putchar(cur[y * W + x] ? '#' : ' ');
        putchar('\n');
    }
    fflush(stdout);
}

int main(void)
{
    struct termios ot, t;
    srand((unsigned)time(NULL) ^ (unsigned)getpid());
    resize();
    cur = malloc(W * H);
    next = malloc(W * H);
    if (!cur || !next)
        return 1;
    memset(next, 0, W * H);
    randomize();

    tcgetattr(0, &ot);
    t = ot;
    t.c_lflag &= ~(ICANON | ECHO);
    t.c_cc[VMIN] = 0;
    t.c_cc[VTIME] = 0;
    tcsetattr(0, TCSANOW, &t);

    printf("\033[2J");
    for (;;) {
        int k = key();
        if (k == 'q' || k == 'Q' || k == 27)
            break;
        if (k == ' ') {
            /* pause until space or q */
            for (;;) {
                int k2 = key();
                if (k2 == ' ')
                    break;
                if (k2 == 'q' || k2 == 'Q' || k2 == 27) {
                    tcsetattr(0, TCSANOW, &ot);
                    printf("\033[2J");
                    return 0;
                }
                usleep(20000);
            }
        }
        if (k == 'r' || k == 'R')
            randomize();
        draw();
        step();
        usleep(100000);
    }
    tcsetattr(0, TCSANOW, &ot);
    printf("\033[2J");
    free(cur);
    free(next);
    return 0;
}
