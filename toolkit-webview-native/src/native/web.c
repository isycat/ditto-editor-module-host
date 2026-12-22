/* What toolkit-web is on every system: its messages, and the rows of a picture that changed (web.h). */
#ifndef _GNU_SOURCE
#define _GNU_SOURCE
#endif
#include "web.h"

#include <stdio.h>
#include <stdlib.h>
#include <string.h>

#ifdef _WIN32
#include <fcntl.h>
#include <io.h>
#include <windows.h>
#else
#include <pthread.h>
#include <unistd.h>
#endif

/* The largest message taken: a page's text, with room to spare. */
#define LARGEST (256u * 1024 * 1024)

static uint32_t u32(const uint8_t *at) { return (uint32_t)at[0] | (uint32_t)at[1] << 8 | (uint32_t)at[2] << 16 | (uint32_t)at[3] << 24; }
static int32_t i32(const uint8_t *at) { return (int32_t)u32(at); }
static float f32(const uint8_t *at) {
    uint32_t bits = u32(at);
    float value;
    memcpy(&value, &bits, 4);
    return value;
}
static void put32(uint8_t *at, uint32_t value) {
    for (int i = 0; i < 4; i++) at[i] = (uint8_t)(value >> (8 * i));
}

/* The output's pipe under a name of its own: the standard output is the errors', so nothing an engine prints is read as a message. */
static FILE *output;

static void say(int kind, const void *first, size_t first_length, const void *rest, size_t rest_length) {
    uint8_t head[5];
    put32(head, (uint32_t)(1 + first_length + rest_length));
    head[4] = (uint8_t)kind;
    fwrite(head, 1, 5, output);
    if (first_length) fwrite(first, 1, first_length, output);
    if (rest_length) fwrite(rest, 1, rest_length, output);
    /* The program that started it reads no more: it has gone. */
    if (fflush(output) != 0) engine_end();
}

/* The picture sent last, which the next is compared with. */
static uint8_t *sent;
static int sent_width, sent_height;
static bool taken = true;

/*
 * The page shown, and where it is scrolled to. A new text of the same page keeps both: the last picture stays until the
 * new text stands, scrolled where the old one was, so typing in its source neither flashes nor jumps.
 */
static char *shown;
static long long scroll_x, scroll_y;
static bool changing;

bool web_may_send(void) { return taken && !changing; }

static void stands(void) {
    if (!changing) return;
    char script[96];
    snprintf(script, sizeof script, "__toolkitWeb.restore(%lld, %lld)", scroll_x, scroll_y);
    engine_script(script);
}

static void show(const char *address, const char *text, size_t length) {
    bool same = shown && strcmp(shown, address) == 0;
    if (!same) {
        /* The first of a page waits too, for its text to be laid out: nothing blank shows before it. */
        free(shown);
        shown = strdup(address);
        scroll_x = scroll_y = 0;
    }
    changing = true;
    engine_show(address, text, length);
}

void web_picture(const uint8_t *pixels, int width, int height, int stride) {
    size_t row = (size_t)width * 4;
    int first = 0, last = height - 1;
    if (sent && sent_width == width && sent_height == height) {
        while (first <= last && memcmp(sent + (size_t)first * row, pixels + (size_t)first * stride, row) == 0) first++;
        if (first > last) return;
        while (memcmp(sent + (size_t)last * row, pixels + (size_t)last * stride, row) == 0) last--;
    } else {
        free(sent);
        sent = malloc(row * (size_t)height);
        if (!sent) web_failed(WEB_ENDED, "out of memory");
        sent_width = width;
        sent_height = height;
    }
    for (int y = first; y <= last; y++) memcpy(sent + (size_t)y * row, pixels + (size_t)y * stride, row);
    uint8_t head[16];
    put32(head, (uint32_t)width);
    put32(head + 4, (uint32_t)height);
    put32(head + 8, (uint32_t)first);
    put32(head + 12, (uint32_t)(last - first + 1));
    taken = false;
    say(WEB_PICTURE, head, 16, sent + (size_t)first * row, row * (size_t)(last - first + 1));
}

/*
 * An engine passes the pointer and the keys to the page's process each in a queue of its own, so with the page busy a key
 * typed after a press arrives before it, in the field left. What follows a press from its first key on is therefore held until
 * the page heard the press (page.js), or for HELD_MILLIS: a press on a scrollbar is none of the page's.
 */
#define HELD_MILLIS 500

typedef struct Held {
    struct Held *next;
    size_t length;
    uint8_t message[];
} Held;

static uint32_t pressed, heard;
static Held *held, **held_end = &held;

/* web_message's own kind, from await_press: the press of this number is waited for no longer. */
enum { PRESS_EXPIRED = 0 };

#ifdef _WIN32
static DWORD WINAPI await_press(void *number) {
    Sleep(HELD_MILLIS);
#else
static void *await_press(void *number) {
    usleep(HELD_MILLIS * 1000);
#endif
    uint8_t *message = malloc(5);
    if (message) {
        message[0] = PRESS_EXPIRED;
        put32(message + 1, (uint32_t)(uintptr_t)number);
        engine_message(message, 5);
    }
    return 0;
}

static void press(void) {
    void *number = (void *)(uintptr_t)++pressed;
#ifdef _WIN32
    HANDLE thread = CreateThread(NULL, 0, await_press, number, 0, NULL);
    if (thread) CloseHandle(thread);
    else heard = pressed;
#else
    pthread_t thread;
    if (pthread_create(&thread, NULL, await_press, number) == 0) pthread_detach(thread);
    else heard = pressed;
#endif
}

/* Holds [message] where it has to wait for a press; false where it is to be done now. */
static bool hold(const uint8_t *message, size_t length) {
    if (heard == pressed || message[0] == WEB_TAKEN || message[0] == PRESS_EXPIRED || (!held && message[0] != WEB_KEY)) return false;
    Held *waiting = malloc(sizeof *waiting + length);
    if (!waiting) web_failed(WEB_ENDED, "out of memory");
    waiting->next = NULL;
    waiting->length = length;
    memcpy(waiting->message, message, length);
    *held_end = waiting;
    held_end = &waiting->next;
    return true;
}

/* The presses up to [number] are heard: does what waited for them, up to a key after a press among it. */
static void hear_presses(uint32_t number) {
    if ((int32_t)(number - heard) <= 0) return;
    heard = number;
    if (heard != pressed) return;
    Held *next = held;
    held = NULL;
    held_end = &held;
    while (next) {
        Held *now = next;
        next = now->next;
        web_message(now->message, now->length);
        free(now);
    }
}

void web_link(const char *address) { say(WEB_LINK, address, strlen(address), NULL, 0); }

void web_failed(int why, const char *said) {
    uint8_t code = (uint8_t)why;
    say(WEB_FAILED, &code, 1, said ? said : "", said ? strlen(said) : 0);
    exit(1);
}

void web_said(const char *message) {
    if (strncmp(message, "pointer:", 8) == 0) say(WEB_POINTER, message + 8, strlen(message + 8), NULL, 0);
    else if (strncmp(message, "choice:", 7) == 0) say(WEB_CHOICE, message + 7, strlen(message + 7), NULL, 0);
    else if (strcmp(message, "pressed:") == 0) {
        if (heard != pressed) hear_presses(heard + 1);
    } else if (strcmp(message, "stands:") == 0) {
        if (changing) say(WEB_SHOWN, NULL, 0, NULL, 0);
        stands();
    } else if (strcmp(message, "restored:") == 0) {
        changing = false;
        if (web_may_send()) engine_ready();
    } else if (strncmp(message, "scrolled:", 9) == 0 && !changing) {
        char *end;
        scroll_x = strtoll(message + 9, &end, 10);
        if (*end == ',') scroll_y = strtoll(end + 1, NULL, 10);
    }
}

/* page.js, as it is. */
static const char PAGE[] = {
#embed "page.js"
    , 0};

char *web_script(const char *post) {
    size_t room = strlen(post) + sizeof PAGE + 32;
    char *script = malloc(room);
    if (!script) web_failed(WEB_ENDED, "out of memory");
    snprintf(script, room, "(() => { const post = %s;\n%s})()", post, PAGE);
    return script;
}

/* A text of [length] bytes with an end, the caller's to free. */
static char *text_of(const uint8_t *at, size_t length) {
    char *text = malloc(length + 1);
    if (!text) web_failed(WEB_ENDED, "out of memory");
    memcpy(text, at, length);
    text[length] = 0;
    return text;
}

void web_message(const uint8_t *message, size_t length) {
    if (hold(message, length)) return;
    const uint8_t *at = message + 1;
    size_t left = length - 1;
    switch (message[0]) {
        case PRESS_EXPIRED:
            if (left >= 4 && (int32_t)(u32(at) - pressed) <= 0) hear_presses(u32(at));
            break;
        case WEB_SIZE:
            if (left >= 12) engine_size(i32(at), i32(at + 4), f32(at + 8));
            break;
        case WEB_SHOW: {
            if (left < 4 || u32(at) > left - 4) break;
            size_t address = u32(at);
            char *where = text_of(at + 4, address), *text = text_of(at + 4 + address, left - 4 - address);
            show(where, text, left - 4 - address);
            free(where);
            free(text);
            break;
        }
        case WEB_MOUSE:
            if (left < 13) break;
            if (at[0] == WEB_DOWN) press();
            engine_mouse(at[0], at[1], at[2], at[3], at[4], f32(at + 5), f32(at + 9));
            break;
        case WEB_WHEEL:
            if (left >= 17) engine_wheel(at[0], f32(at + 1), f32(at + 5), f32(at + 9), f32(at + 13));
            break;
        case WEB_KEY: {
            if (left < 11 || u32(at + 7) > left - 11) break;
            size_t code = u32(at + 7);
            const uint8_t *next = at + 11 + code;
            size_t rest = left - 11 - code;
            if (rest < 4 || u32(next) > rest - 4) break;
            size_t key = u32(next);
            char *codes = text_of(at + 11, code), *keys = text_of(next + 4, key), *typed = text_of(next + 4 + key, rest - 4 - key);
            engine_key(at[0] != 0, at[1], at[2] != 0, i32(at + 3), codes, keys, typed);
            free(codes);
            free(keys);
            free(typed);
            break;
        }
        case WEB_FOCUS:
            if (left >= 1) engine_focus(at[0] != 0);
            break;
        case WEB_TAKEN:
            taken = true;
            if (web_may_send()) engine_ready();
            break;
        case WEB_CHOOSE:
            if (left >= 4) {
                char script[64];
                snprintf(script, sizeof script, "__toolkitWeb.choose(%d)", (int)i32(at));
                engine_script(script);
            }
            break;
    }
}

static bool read_whole(uint8_t *into, size_t length) { return fread(into, 1, length, stdin) == length; }

#ifdef _WIN32
static DWORD WINAPI hear(void *unused) {
#else
static void *hear(void *unused) {
#endif
    (void)unused;
    for (;;) {
        uint8_t head[4];
        if (!read_whole(head, 4)) break;
        uint32_t length = u32(head);
        if (length == 0 || length > LARGEST) break;
        uint8_t *message = malloc(length);
        if (!message || !read_whole(message, length)) break;
        engine_message(message, length);
    }
    engine_end();
}

const char *web_directory = "";

#ifdef _WIN32
int wmain(int count, wchar_t **words) {
    if (count > 1) {
        int length = WideCharToMultiByte(CP_UTF8, 0, words[1], -1, NULL, 0, NULL, NULL);
        char *directory = malloc((size_t)length);
        if (directory && WideCharToMultiByte(CP_UTF8, 0, words[1], -1, directory, length, NULL, NULL)) web_directory = directory;
    }
    int own = _dup(1);
    _setmode(own, _O_BINARY);
    _setmode(0, _O_BINARY);
    _dup2(2, 1);
    output = _fdopen(own, "wb");
    engine_prepare();
    CloseHandle(CreateThread(NULL, 0, hear, NULL, 0, NULL));
#else
int main(int count, char **words) {
    if (count > 1) web_directory = words[1];
    int own = dup(1);
    dup2(2, 1);
    output = fdopen(own, "wb");
    engine_prepare();
    pthread_t thread;
    pthread_create(&thread, NULL, hear, NULL);
#endif
    engine_run();
}
