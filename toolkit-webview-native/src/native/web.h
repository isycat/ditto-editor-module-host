/*
 * toolkit-web: a page drawn by the system's own web engine, in a process of its own, as pictures for the program that
 * started it to show (docs/webview.md). One program per system: web.c is every system's (the messages, the pictures'
 * changed rows), and each engine one file (engine_linux.c, engine_windows.c, engine_mac.c) with the functions below.
 *
 * Messages pass on the standard input and output, each [length: u32][kind: u8][length - 1 bytes], little-endian; a text
 * is UTF-8. The program ends as its input does. Its one argument is web_directory.
 */
#ifndef TOOLKIT_WEB_H
#define TOOLKIT_WEB_H

#include <stdbool.h>
#include <stddef.h>
#include <stdint.h>

/* What the program asks. */
enum {
    WEB_SIZE = 1,   /* i32 width, i32 height (device pixels), f32 scale */
    WEB_SHOW = 2,   /* u32 length, the page's address; the rest, its text */
    WEB_MOUSE = 3,  /* u8 what (WEB_MOVE...), u8 button (1 left, 2 middle, 3 right), u8 clicks, u8 modifiers, u8 buttons held, f32 x, f32 y */
    WEB_WHEEL = 4,  /* u8 modifiers, f32 x, f32 y, f32 across, f32 down (device pixels to scroll by) */
    WEB_KEY = 5,    /* u8 down, u8 modifiers, u8 repeated, i32 Windows virtual key code, u32 length, its DOM code; u32 length, its DOM key; the rest, the text it types */
    WEB_FOCUS = 6,  /* u8 focused */
    WEB_TAKEN = 7,  /* the last picture is taken: the next may come */
    WEB_CHOOSE = 8, /* i32 the option chosen of the choice open (WEB_CHOICE); -1 for none */
};

/* What it says back. */
enum {
    WEB_PICTURE = 1, /* i32 width, i32 height, i32 first row, i32 rows; the rows, BGRA premultiplied */
    WEB_POINTER = 2, /* the pointer's shape, as CSS names it */
    WEB_LINK = 3,    /* the address of a link the person followed out of the page */
    WEB_FAILED = 4,  /* u8 why (WEB_NO_ENGINE...), then what the system says of it; the program ends after it */
    WEB_CHOICE = 5,  /* a choice (<select>) opened: JSON, its lower left corner and width in the page's (CSS) pixels, its options and the one chosen */
    WEB_SHOWN = 6,   /* the page asked for last stands: its next picture is of it */
};

enum { WEB_MOVE = 0, WEB_DOWN = 1, WEB_UP = 2, WEB_LEAVE = 3 };
enum { WEB_SHIFT = 1, WEB_CTRL = 2, WEB_ALT = 4, WEB_META = 8 };
enum { WEB_NO_ENGINE = 1, WEB_NO_DISPLAY = 2, WEB_ENDED = 3 };

/* Given by web.c, called on the engine's thread. */

/* Whether a picture may be sent now: the one before was taken, and the page is not being changed for its next text. */
bool web_may_send(void);
/* Sends [pixels] (BGRA premultiplied, [stride] bytes a row) where they differ from the picture sent last. */
void web_picture(const uint8_t *pixels, int width, int height, int stride);
/* What the page's script said (page.js): that it heard a press, a pointer's shape, a choice, that it stands, where it is scrolled to. An engine
 * says "stands:" itself once a page has loaded, for one whose script never ran. */
void web_said(const char *message);
void web_link(const char *address);
/* Says why no page shows, and ends the program. */
_Noreturn void web_failed(int why, const char *said);
/* The script every page runs with, before its own (page.js); [post] is this engine's function that says a text to it. */
char *web_script(const char *post);
/* The directory the program that started it gives an engine that must keep files, UTF-8; empty where it gives none. */
extern const char *web_directory;

/* Given by each engine, called on its thread but for the first four. */

/* Before any message: what engine_message and engine_end stand on. */
void engine_prepare(void);
/* Starts the engine and runs its loop until the input ends; never returns. */
_Noreturn void engine_run(void);
/* Runs web_message(message, length) on the engine's thread, in order, and frees message; from any thread. */
void engine_message(uint8_t *message, size_t length);
/* Ends the program from the input's thread. */
_Noreturn void engine_end(void);

void engine_size(int width, int height, float scale);
/* Shows [text] as the page at [address], as if the file there held it. */
void engine_show(const char *address, const char *text, size_t length);
void engine_mouse(int what, int button, int clicks, int modifiers, int held, float x, float y);
void engine_wheel(int modifiers, float x, float y, float across, float down);
void engine_key(bool down, int modifiers, bool repeated, int virtual_key, const char *code, const char *key, const char *text);
void engine_focus(bool focused);
/* Runs [script] in the page, beside its own (page.js's world). */
void engine_script(const char *script);
/* A picture may be sent again (web_may_send): the engine sends its next, where the page changed since. */
void engine_ready(void);

void web_message(const uint8_t *message, size_t length);

#endif
