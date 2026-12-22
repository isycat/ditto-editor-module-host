/*
 * toolkit-web on Linux: the system's WebKitGTK (its package, never ours), loaded as the program runs, so neither the
 * build nor a machine without it needs it. The page is a WebKitWebView in a GtkOffscreenWindow, which no screen shows:
 * its drawing is read as it changes, and what the person does in the program's view is given to it as GDK's events.
 *
 * GTK 3 is the last GTK that draws a widget off the screen for a program to read; its interface is frozen, so what is
 * declared here of it (no header is needed to build) stays as it is.
 */
#ifndef _GNU_SOURCE
#define _GNU_SOURCE
#endif
#include "web.h"

#include <dlfcn.h>
#include <math.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <unistd.h>

typedef struct { int type; void *window; int8_t send_event; uint32_t time; double x, y; double *axes; unsigned state; int16_t is_hint; void *device; double x_root, y_root; } Motion;
typedef struct { int type; void *window; int8_t send_event; uint32_t time; double x, y; double *axes; unsigned state; unsigned button; void *device; double x_root, y_root; } Button;
typedef struct { int type; void *window; int8_t send_event; uint32_t time; double x, y; unsigned state; int direction; void *device; double x_root, y_root, delta_x, delta_y; unsigned is_stop : 1; } Scroll;
typedef struct { int type; void *window; int8_t send_event; uint32_t time; unsigned state; unsigned keyval; int length; char *string; uint16_t hardware_keycode; uint8_t group; unsigned is_modifier : 1; } Key;
typedef struct { int type; void *window; int8_t send_event; void *subwindow; uint32_t time; double x, y, x_root, y_root; int mode, detail, focus; unsigned state; } Crossing;
typedef struct { int type; void *window; int8_t send_event; int16_t in; } Focus;
typedef struct { unsigned keycode; int group, level; } KeymapKey;

enum { MOTION_NOTIFY = 3, BUTTON_PRESS = 4, BUTTON_RELEASE = 7, KEY_PRESS = 8, KEY_RELEASE = 9, ENTER_NOTIFY = 10, LEAVE_NOTIFY = 11, FOCUS_CHANGE = 12, SCROLL = 31 };
enum { SHIFT_MASK = 1, CONTROL_MASK = 4, MOD1_MASK = 8, BUTTON1_MASK = 1 << 8, SUPER_MASK = 1 << 26 };
enum { SCROLL_SMOOTH = 4 };
enum { INJECT_ALL_FRAMES = 0, INJECT_AT_START = 0 };
enum { LOAD_STARTED = 0, LOAD_FINISHED = 3 };
enum { POLICY_NAVIGATION = 0, POLICY_NEW_WINDOW = 1, POLICY_RESPONSE = 2 };
enum { NAVIGATION_LINK = 0, NAVIGATION_FORM = 1, NAVIGATION_FORM_AGAIN = 4 };
enum { ARGB32 = 0 };

/* Every function used of the libraries, by the name each has there. */
#define FUNCTIONS(F) \
    F(int, gtk_init_check, (int *, char ***)) \
    F(void, gtk_main, (void)) \
    F(void *, gtk_offscreen_window_new, (void)) \
    F(void, gtk_container_add, (void *, void *)) \
    F(void, gtk_widget_show_all, (void *)) \
    F(void, gtk_widget_set_size_request, (void *, int, int)) \
    F(void, gtk_window_set_default_size, (void *, int, int)) \
    F(void, gtk_window_resize, (void *, int, int)) \
    F(void, gtk_widget_grab_focus, (void *)) \
    F(void *, gtk_widget_get_window, (void *)) \
    F(int, gtk_widget_get_allocated_width, (void *)) \
    F(int, gtk_widget_get_allocated_height, (void *)) \
    F(void, gtk_widget_draw, (void *, void *)) \
    F(int, gtk_widget_event, (void *, void *)) \
    F(void *, gtk_settings_get_default, (void)) \
    F(void *, gdk_event_new, (int)) \
    F(void, gdk_event_free, (void *)) \
    F(void, gdk_event_set_device, (void *, void *)) \
    F(void *, gdk_display_get_default, (void)) \
    F(void *, gdk_display_get_default_seat, (void *)) \
    F(void *, gdk_seat_get_pointer, (void *)) \
    F(void *, gdk_seat_get_keyboard, (void *)) \
    F(unsigned, gdk_unicode_to_keyval, (uint32_t)) \
    F(unsigned, gdk_keyval_from_name, (const char *)) \
    F(void *, gdk_keymap_get_for_display, (void *)) \
    F(int, gdk_keymap_get_entries_for_keyval, (void *, unsigned, KeymapKey **, int *)) \
    F(void *, g_object_ref, (void *)) \
    F(void, g_object_unref, (void *)) \
    F(void, g_object_set, (void *, const char *, ...)) \
    F(unsigned long, g_signal_connect_data, (void *, const char *, void *, void *, void *, int)) \
    F(unsigned, g_idle_add, (int (*)(void *), void *)) \
    F(unsigned, g_idle_add_full, (int, int (*)(void *), void *, void *)) \
    F(int64_t, g_get_monotonic_time, (void)) \
    F(void, g_free, (void *)) \
    F(void *, g_bytes_new, (const void *, size_t)) \
    F(void, g_bytes_unref, (void *)) \
    F(uint32_t, g_utf8_get_char, (const char *)) \
    F(void *, cairo_image_surface_create_for_data, (unsigned char *, int, int, int, int)) \
    F(void *, cairo_create, (void *)) \
    F(void, cairo_destroy, (void *)) \
    F(void, cairo_surface_flush, (void *)) \
    F(void, cairo_surface_destroy, (void *)) \
    F(char *, jsc_value_to_string, (void *)) \
    F(void *, webkit_web_context_new_ephemeral, (void)) \
    F(void *, webkit_user_content_manager_new, (void)) \
    F(void, webkit_user_content_manager_add_script, (void *, void *)) \
    F(int, webkit_user_content_manager_register_script_message_handler_in_world, (void *, const char *, const char *)) \
    F(void *, webkit_user_script_new_for_world, (const char *, int, int, const char *, const char *const *, const char *const *)) \
    F(void *, webkit_javascript_result_get_js_value, (void *)) \
    F(void *, webkit_web_view_get_settings, (void *)) \
    F(void, webkit_web_view_set_zoom_level, (void *, double)) \
    F(void, webkit_web_view_load_bytes, (void *, void *, const char *, const char *, const char *)) \
    F(void, webkit_web_view_stop_loading, (void *)) \
    F(const char *, webkit_web_view_get_uri, (void *)) \
    F(void, webkit_web_view_run_javascript_in_world, (void *, const char *, const char *, void *, void *, void *)) \
    F(void *, webkit_navigation_policy_decision_get_navigation_action, (void *)) \
    F(int, webkit_navigation_action_get_navigation_type, (void *)) \
    F(void *, webkit_navigation_action_get_request, (void *)) \
    F(const char *, webkit_uri_request_get_uri, (void *)) \
    F(void, webkit_policy_decision_ignore, (void *)) \
    F(void, webkit_download_cancel, (void *)) \
    F(void, webkit_permission_request_deny, (void *)) \
    F(void, webkit_file_chooser_request_cancel, (void *))

#define DECLARE(returns, name, arguments) static returns(*name) arguments;
FUNCTIONS(DECLARE)
static void *(*g_object_new)(size_t, const char *, ...);
static size_t (*webkit_web_view_get_type)(void);

/* The world the page's own scripts do not see (page.js). */
#define WORLD "toolkit-web"

static void *view, *offscreen;
static int width = 1, height = 1;
static unsigned held_buttons;
static double pointer_x, pointer_y;
static bool inside;

/* The page's drawing as read last, and whether it changed since. */
static uint8_t *pixels;
static int pixels_width, pixels_height;
static bool damaged, reading;

/* The page shown: where a link leaves it from. */
static char *address;

_Noreturn void engine_end(void) { _exit(0); }

typedef struct { uint8_t *message; size_t length; } Message;

static int hand_over(void *given) {
    Message *message = given;
    web_message(message->message, message->length);
    free(message->message);
    free(message);
    return 0;
}

/* Set once the engine's loop takes messages: the input's thread waits for it. */
static volatile int started;

void engine_prepare(void) { started = 0; }

void engine_message(uint8_t *message, size_t length) {
    while (!__atomic_load_n(&started, __ATOMIC_ACQUIRE)) usleep(1000);
    Message *given = malloc(sizeof *given);
    *given = (Message){message, length};
    /* Before the page's drawing (GDK's redraws are at 120), so what the person does shows in the next picture. */
    g_idle_add_full(0, hand_over, given, NULL);
}

/* Reads the page's drawing and sends it. */
static int read_page(void *unused) {
    (void)unused;
    reading = false;
    if (!damaged || !web_may_send()) return 0;
    damaged = false;
    int w = gtk_widget_get_allocated_width(view), h = gtk_widget_get_allocated_height(view);
    if (w < 1 || h < 1) return 0;
    if (w != pixels_width || h != pixels_height) {
        free(pixels);
        pixels = malloc((size_t)w * 4 * (size_t)h);
        if (!pixels) web_failed(WEB_ENDED, "out of memory");
        pixels_width = w;
        pixels_height = h;
    }
    /* A page is drawn on white where it says nothing, as a browser draws it. */
    memset(pixels, 0xff, (size_t)w * 4 * (size_t)h);
    void *surface = cairo_image_surface_create_for_data(pixels, ARGB32, w, h, w * 4);
    void *drawing = cairo_create(surface);
    gtk_widget_draw(view, drawing);
    cairo_destroy(drawing);
    cairo_surface_flush(surface);
    cairo_surface_destroy(surface);
    web_picture(pixels, w, h, w * 4);
    return 0;
}

void engine_ready(void) {
    if (!damaged || reading) return;
    reading = true;
    g_idle_add(read_page, NULL);
}

static int on_damage(void *widget, void *event, void *unused) {
    (void)widget, (void)event, (void)unused;
    damaged = true;
    engine_ready();
    return 0;
}

static void on_message(void *manager, void *result, void *unused) {
    (void)manager, (void)unused;
    char *said = jsc_value_to_string(webkit_javascript_result_get_js_value(result));
    web_said(said);
    g_free(said);
}

/* Whether [to] is a place in the page shown: its address, whatever follows a #. */
static bool in_page(const char *to) {
    size_t length = strcspn(address, "#");
    return strncmp(to, address, length) == 0 && (to[length] == 0 || to[length] == '#');
}

/* A link leaves for the program to follow; the preview stays on its page. What a page loads into its own frames loads. */
static int on_policy(void *web, void *decision, int kind, void *unused) {
    (void)web, (void)unused;
    if (kind == POLICY_RESPONSE) return 0;
    void *action = webkit_navigation_policy_decision_get_navigation_action(decision);
    const char *to = webkit_uri_request_get_uri(webkit_navigation_action_get_request(action));
    int type = webkit_navigation_action_get_navigation_type(action);
    if (kind == POLICY_NEW_WINDOW || (type == NAVIGATION_LINK && !in_page(to))) {
        webkit_policy_decision_ignore(decision);
        web_link(to);
        return 1;
    }
    if (type == NAVIGATION_FORM || type == NAVIGATION_FORM_AGAIN) {
        webkit_policy_decision_ignore(decision);
        return 1;
    }
    return 0;
}

static void on_load(void *web, int event, void *unused) {
    (void)unused;
    const char *at = webkit_web_view_get_uri(web);
    /* A script sending the whole page elsewhere (location = ...): the preview is of this page alone. */
    if (event == LOAD_STARTED && at && address && !in_page(at)) webkit_web_view_stop_loading(web);
    if (event == LOAD_FINISHED) web_said("stands:");
}

/* What would open a window of the engine's own does not: a menu, a script's alert, a file chooser, a print, a page's own window. */
static int on_menu(void *web, void *menu, void *event, void *hit, void *unused) { (void)web, (void)menu, (void)event, (void)hit, (void)unused; return 1; }
static int on_dialog(void *web, void *dialog, void *unused) { (void)web, (void)dialog, (void)unused; return 1; }
static int on_file_chooser(void *web, void *request, void *unused) { (void)web, (void)unused; webkit_file_chooser_request_cancel(request); return 1; }
static int on_permission(void *web, void *request, void *unused) { (void)web, (void)unused; webkit_permission_request_deny(request); return 1; }
static int on_print(void *web, void *operation, void *unused) { (void)web, (void)operation, (void)unused; return 1; }
static int on_fullscreen(void *web, void *unused) { (void)web, (void)unused; return 1; }
static void on_download(void *context, void *download, void *unused) { (void)context, (void)unused; webkit_download_cancel(download); }
static void on_ended(void *web, int why, void *unused) { (void)web, (void)unused; web_failed(WEB_ENDED, why == 1 ? "the page took more memory than it may" : "WebKitGTK's page process ended"); }

static void connect(void *object, const char *signal, void *handler) { g_signal_connect_data(object, signal, handler, NULL, NULL, 0); }

_Noreturn void engine_run(void) {
    /* WebKitGTK for GTK 3, by libsoup 3 or, on older systems, 2: the same functions. */
    void *library = NULL;
    for (const char *const *name = (const char *const[]){"libwebkit2gtk-4.1.so.0", "libwebkit2gtk-4.0.so.37", NULL}; *name && !library; name++)
        library = dlopen(*name, RTLD_NOW | RTLD_GLOBAL);
    if (!library) web_failed(WEB_NO_ENGINE, dlerror());
#define FIND(returns, name, arguments) \
    if (!(*(void **)&name = dlsym(library, #name))) web_failed(WEB_NO_ENGINE, "WebKitGTK has no " #name);
    FUNCTIONS(FIND)
    FIND(, g_object_new, )
    FIND(, webkit_web_view_get_type, )

    /* A pixel of the page's drawing is one of the program's: the scale is the page's zoom (engine_size). */
    setenv("GDK_SCALE", "1", 1);
    setenv("GDK_DPI_SCALE", "1", 1);
    if (!gtk_init_check(NULL, NULL)) web_failed(WEB_NO_DISPLAY, "GTK reaches no display");
    /* 96 dots an inch, in 1024ths: the page's points are CSS's, whatever the desktop's text is scaled by. */
    g_object_set(gtk_settings_get_default(), "gtk-xft-dpi", 96 * 1024, NULL);

    /* Nothing kept: no cookies, no cache, no history on the disk. */
    void *context = webkit_web_context_new_ephemeral();
    void *content = webkit_user_content_manager_new();
    webkit_user_content_manager_register_script_message_handler_in_world(content, "toolkit", WORLD);
    connect(content, "script-message-received::toolkit", on_message);
    webkit_user_content_manager_add_script(content, webkit_user_script_new_for_world(web_script("(text) => webkit.messageHandlers.toolkit.postMessage(text)"), INJECT_ALL_FRAMES, INJECT_AT_START, WORLD, NULL, NULL));
    view = g_object_new(webkit_web_view_get_type(), "web-context", context, "user-content-manager", content, NULL);
    connect(context, "download-started", on_download);
    connect(view, "decide-policy", on_policy);
    connect(view, "load-changed", on_load);
    connect(view, "context-menu", on_menu);
    connect(view, "script-dialog", on_dialog);
    connect(view, "run-file-chooser", on_file_chooser);
    connect(view, "permission-request", on_permission);
    connect(view, "print", on_print);
    connect(view, "enter-fullscreen", on_fullscreen);
    connect(view, "web-process-terminated", on_ended);

    offscreen = gtk_offscreen_window_new();
    connect(offscreen, "damage-event", on_damage);
    gtk_container_add(offscreen, view);
    gtk_widget_show_all(offscreen);
    __atomic_store_n(&started, 1, __ATOMIC_RELEASE);
    gtk_main();
    exit(0);
}

void engine_size(int w, int h, float scale) {
    width = w < 1 ? 1 : w;
    height = h < 1 ? 1 : h;
    webkit_web_view_set_zoom_level(view, scale > 0 ? scale : 1);
    gtk_widget_set_size_request(view, width, height);
    gtk_window_resize(offscreen, width, height);
}

void engine_show(const char *at, const char *text, size_t length) {
    free(address);
    address = strdup(at);
    void *bytes = g_bytes_new(text, length);
    webkit_web_view_load_bytes(view, bytes, "text/html", "UTF-8", address);
    g_bytes_unref(bytes);
}

static uint32_t now(void) { return (uint32_t)(g_get_monotonic_time() / 1000); }

static unsigned state_of(int modifiers) {
    return (modifiers & WEB_SHIFT ? SHIFT_MASK : 0u) | (modifiers & WEB_CTRL ? CONTROL_MASK : 0u) | (modifiers & WEB_ALT ? MOD1_MASK : 0u) |
        (modifiers & WEB_META ? SUPER_MASK : 0u) | held_buttons;
}

/* An event of [type] for the page's window, from the person's pointer or keyboard. */
static void *event_of(int type, bool keyboard) {
    Motion *event = gdk_event_new(type);
    event->window = g_object_ref(gtk_widget_get_window(view));
    event->send_event = 1;
    void *seat = gdk_display_get_default_seat(gdk_display_get_default());
    gdk_event_set_device(event, keyboard ? gdk_seat_get_keyboard(seat) : gdk_seat_get_pointer(seat));
    return event;
}

static void give(void *event) {
    gtk_widget_event(view, event);
    gdk_event_free(event);
}

static void cross(bool enter, int modifiers) {
    if (inside == enter) return;
    inside = enter;
    Crossing *event = event_of(enter ? ENTER_NOTIFY : LEAVE_NOTIFY, false);
    event->time = now();
    event->x = event->x_root = enter ? pointer_x : -1;
    event->y = event->y_root = enter ? pointer_y : -1;
    event->state = state_of(modifiers);
    give(event);
}

void engine_mouse(int what, int button, int clicks, int modifiers, int held, float x, float y) {
    (void)clicks; /* WebKitGTK counts them itself, by the desktop's double-click time. */
    if (what == WEB_LEAVE) {
        cross(false, modifiers);
        return;
    }
    pointer_x = x;
    pointer_y = y;
    /* GDK's state is of before the event: the button pressed is not in it yet, the one let go still is. */
    held_buttons = (held & 1 ? BUTTON1_MASK : 0u) | (held & 2 ? BUTTON1_MASK << 1 : 0u) | (held & 4 ? BUTTON1_MASK << 2 : 0u);
    cross(true, modifiers);
    if (what == WEB_MOVE) {
        Motion *event = event_of(MOTION_NOTIFY, false);
        event->time = now();
        event->x = event->x_root = x;
        event->y = event->y_root = y;
        event->state = state_of(modifiers);
        give(event);
        return;
    }
    unsigned own = BUTTON1_MASK << (button - 1);
    held_buttons = what == WEB_DOWN ? held_buttons & ~own : held_buttons | own;
    Button *event = event_of(what == WEB_DOWN ? BUTTON_PRESS : BUTTON_RELEASE, false);
    event->time = now();
    event->x = event->x_root = x;
    event->y = event->y_root = y;
    event->state = state_of(modifiers);
    event->button = (unsigned)button;
    give(event);
    held_buttons = what == WEB_DOWN ? held_buttons | own : held_buttons & ~own;
}

/* The pixels WebKitGTK scrolls by for one unit of a smooth scroll in a view [length] pixels long: GTK's own rule for its scrollbars. */
static double step(int length) { return pow(length, 2.0 / 3); }

void engine_wheel(int modifiers, float x, float y, float across, float down) {
    Scroll *event = event_of(SCROLL, false);
    event->time = now();
    event->x = event->x_root = x;
    event->y = event->y_root = y;
    event->state = state_of(modifiers);
    event->direction = SCROLL_SMOOTH;
    event->delta_x = across / step(width);
    event->delta_y = down / step(height);
    give(event);
}

/* The keys the DOM names otherwise than X's keysyms. */
static const char *const NAMED[][2] = {
    {"Enter", "Return"}, {"Backspace", "BackSpace"}, {"ArrowLeft", "Left"}, {"ArrowRight", "Right"}, {"ArrowUp", "Up"}, {"ArrowDown", "Down"},
    {"PageUp", "Page_Up"}, {"PageDown", "Page_Down"}, {"Shift", "Shift_L"}, {"Control", "Control_L"}, {"Alt", "Alt_L"}, {"Meta", "Super_L"},
    {"CapsLock", "Caps_Lock"}, {"NumLock", "Num_Lock"}, {"ScrollLock", "Scroll_Lock"}, {"ContextMenu", "Menu"}, {"AltGraph", "ISO_Level3_Shift"}, {NULL, NULL},
};

static unsigned keyval_of(const char *key) {
    for (int i = 0; NAMED[i][0]; i++)
        if (strcmp(NAMED[i][0], key) == 0) return gdk_keyval_from_name(NAMED[i][1]);
    uint32_t first = key[0] ? g_utf8_get_char(key) : 0;
    /* One character is itself; a longer word a key's name (Escape, Tab, Delete, F5), the same in both. */
    size_t bytes = first < 0x80 ? 1 : first < 0x800 ? 2 : first < 0x10000 ? 3 : 4;
    if (!first) return 0;
    return key[bytes] == 0 ? gdk_unicode_to_keyval(first) : gdk_keyval_from_name(key);
}

void engine_key(bool down, int modifiers, bool repeated, int virtual_key, const char *code, const char *key, const char *text) {
    (void)repeated, (void)virtual_key, (void)code, (void)text;
    unsigned value = keyval_of(key);
    if (!value || value == 0xffffff) return;
    Key *event = event_of(down ? KEY_PRESS : KEY_RELEASE, true);
    event->time = now();
    event->state = state_of(modifiers);
    event->keyval = value;
    KeymapKey *keys = NULL;
    int count = 0;
    if (gdk_keymap_get_entries_for_keyval(gdk_keymap_get_for_display(gdk_display_get_default()), value, &keys, &count) && count > 0) {
        event->hardware_keycode = (uint16_t)keys[0].keycode;
        event->group = (uint8_t)keys[0].group;
    }
    g_free(keys);
    give(event);
}

void engine_focus(bool focused) {
    if (focused) gtk_widget_grab_focus(view);
    Focus *event = event_of(FOCUS_CHANGE, true);
    event->in = focused;
    give(event);
}

void engine_script(const char *script) { webkit_web_view_run_javascript_in_world(view, script, WORLD, NULL, NULL, NULL); }
