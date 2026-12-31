/* snake - tiny terminal snake game for PocketOS */
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <unistd.h>
#include <termios.h>
#include <sys/select.h>
#include <time.h>

#define W 36
#define H 18
#define MAXLEN (W * H)

static struct termios ot;
static int dirx = 1, diry = 0;
static int sx[MAXLEN], sy[MAXLEN], slen = 4;
static int foodx = 20, foody = 9;
static int score = 0, best = 0;
static int speed = 130000;
static char field[H][W];

static void rawmode(void)
{
    struct termios t;
    tcgetattr(0, &ot);
    t = ot;
    t.c_lflag &= ~(ICANON | ECHO);
    t.c_cc[VMIN] = 0;
    t.c_cc[VTIME] = 0;
    tcsetattr(0, TCSANOW, &t);
}

static void cooked(void)
{
    tcsetattr(0, TCSANOW, &ot);
}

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

static void place_food(void)
{
    do {
        foodx = 1 + rand() % (W - 2);
        foody = 1 + rand() % (H - 2);
    } while (field[foody][foodx]);
    field[foody][foodx] = 2;
}

static void reset(void)
{
    int i;
    memset(field, 0, sizeof field);
    slen = 4;
    score = 0;
    speed = 130000;
    dirx = 1;
    diry = 0;
    for (i = 0; i < slen; i++) {
        sx[i] = 10 - i;
        sy[i] = 9;
        field[9][10 - i] = 1;
    }
    place_food();
}

static void draw(void)
{
    int x, y;
    printf("\033[H\033[2J");
    printf("  S N A K E     score %d   best %d\n", score, best);
    printf("  arrows / WASD to move, q to quit\n\n");
    for (y = 0; y < H; y++) {
        putchar('#');
        for (x = 0; x < W; x++)
            putchar(field[y][x] == 1 ? 'O' : (field[y][x] == 2 ? '*' : ' '));
        printf("#\n");
    }
    for (x = 0; x < W + 2; x++)
        putchar('#');
    putchar('\n');
    fflush(stdout);
}

static void die(void)
{
    if (score > best)
        best = score;
    printf("\n\n  Game over - score %d (best %d).  Press r to retry, q to quit.\n",
           score, best);
    fflush(stdout);
    for (;;) {
        int k = key();
        if (k == 'q' || k == 'Q' || k == 27) {
            cooked();
            printf("\033[H\033[2J");
            exit(0);
        }
        if (k == 'r' || k == 'R') {
            reset();
            return;
        }
        usleep(20000);
    }
}

int main(void)
{
    int i;
    srand((unsigned)time(NULL) ^ (unsigned)getpid());
    rawmode();
    reset();
    for (;;) {
        int k = key();
        if (k == 27) {
            /* escape sequence: arrow keys arrive as ESC [ A/B/C/D */
            int k2 = key(), k3 = key();
            if (k2 == -1) {
                cooked();
                printf("\033[H\033[2J");
                return 0;
            }
            if (k2 == '[' || k2 == 'O') {
                if (k3 == 'A') { if (diry != 1) { dirx = 0; diry = -1; } }
                else if (k3 == 'B') { if (diry != -1) { dirx = 0; diry = 1; } }
                else if (k3 == 'C') { if (dirx != -1) { dirx = 1; diry = 0; } }
                else if (k3 == 'D') { if (dirx != 1) { dirx = -1; diry = 0; } }
            }
        } else if (k != -1) {
            switch (k) {
            case 'q': case 'Q':
                cooked();
                printf("\033[H\033[2J");
                return 0;
            case 'w': case 'W':
                if (diry != 1) { dirx = 0; diry = -1; }
                break;
            case 's': case 'S':
                if (diry != -1) { dirx = 0; diry = 1; }
                break;
            case 'a': case 'A':
                if (dirx != 1) { dirx = -1; diry = 0; }
                break;
            case 'd': case 'D':
                if (dirx != -1) { dirx = 1; diry = 0; }
                break;
            }
        }
        draw();
        usleep(speed);

        int nx = sx[0] + dirx;
        int ny = sy[0] + diry;
        if (nx < 0 || nx >= W || ny < 0 || ny >= H || field[ny][nx] == 1) {
            die();
            continue;
        }
        int ate = field[ny][nx] == 2;
        if (ate) {
            score += 10;
            slen++;
            if (speed > 50000)
                speed -= 5000;
            place_food();
        } else {
            field[sy[slen - 1]][sx[slen - 1]] = 0;
        }
        for (i = slen - 1; i > 0; i--) {
            sx[i] = sx[i - 1];
            sy[i] = sy[i - 1];
        }
        sx[0] = nx;
        sy[0] = ny;
        field[ny][nx] = 1;
    }
}
