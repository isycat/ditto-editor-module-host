/*
 * toolkit-web on macOS: the system's WKWebView in a window no screen shows, its page read with WKWebView's own
 * takeSnapshot. It tells of no change of its drawing, so it is read again as the person does something and as the page
 * says something, then less and less often while nothing changes (read_soon).
 *
 * WebKit gives a page's text and the files beside it together only for a scheme of the program's own, so the page is at
 * toolkit-page:///its/path in place of file:///its/path: its own address answers with the text the program gave, every
 * other with the file there, which no script may read, as a browser lets none read a file.
 *
 * Written in C through the Objective-C runtime, loaded as the program runs: no Mac is needed to build it.
 */
#include "web.h"

#include <dispatch/dispatch.h>
#include <dlfcn.h>
#include <math.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <unistd.h>

typedef void *id;
typedef void *SEL;
typedef struct { double x, y; } Point;
typedef struct { double x, y, width, height; } Rect;

static id (*objc_getClass)(const char *);
static SEL (*sel_registerName)(const char *);
static id (*objc_allocateClassPair)(id, const char *, size_t);
static void (*objc_registerClassPair)(id);
static signed char (*class_addMethod)(id, SEL, void *, const char *);
static signed char (*class_addProtocol)(id, id);
static id (*objc_getProtocol)(const char *);
static void *(*objc_autoreleasePoolPush)(void);
static void (*objc_autoreleasePoolPop)(void *);
static void *objc_msgSend;

static id (*CGColorSpaceCreateWithName)(id);
static id (*CGBitmapContextCreate)(void *, size_t, size_t, size_t, size_t, id, uint32_t);
static void (*CGContextDrawImage)(id, Rect, id);
static void (*CGContextRelease)(id);
static id (*CGEventCreateScrollWheelEvent)(id, uint32_t, uint32_t, int32_t, ...);
static void (*CGEventSetLocation)(id, Point);
static void (*CGEventSetFlags)(id, uint64_t);
static uint32_t (*CGMainDisplayID)(void);
static size_t (*CGDisplayPixelsHigh)(uint32_t);
static void (*CFRelease)(id);
static id sRGB;

#define CALL(returns, to, name) (((returns(*)(id, SEL))objc_msgSend)((to), sel_registerName(name)))
#define CALL1(returns, to, name, A, a) (((returns(*)(id, SEL, A))objc_msgSend)((to), sel_registerName(name), (a)))
#define CALL2(returns, to, name, A, a, B, b) (((returns(*)(id, SEL, A, B))objc_msgSend)((to), sel_registerName(name), (a), (b)))
#define CALL3(returns, to, name, A, a, B, b, C, c) (((returns(*)(id, SEL, A, B, C))objc_msgSend)((to), sel_registerName(name), (a), (b), (c)))
#define CALL4(returns, to, name, A, a, B, b, C, c, D, d) (((returns(*)(id, SEL, A, B, C, D))objc_msgSend)((to), sel_registerName(name), (a), (b), (c), (d)))
#define NEW(class) CALL(id, CALL(id, objc_getClass(class), "alloc"), "init")

static id string(const char *of) { return CALL1(id, objc_getClass("NSString"), "stringWithUTF8String:", const char *, of ? of : ""); }
static const char *characters(id of) {
    const char *said = of ? CALL(const char *, of, "UTF8String") : NULL;
    return said ? said : "";
}

/* A block as the compiler lays one out: what WebKit calls back, and what it gives to be called. */
typedef struct Block {
    void *isa;
    int flags, reserved;
    void *invoke;
    const void *description;
} Block;
static const struct { unsigned long reserved, size; } BLOCK_SIZE = {0, sizeof(Block)};
enum { BLOCK_IS_GLOBAL = 1 << 28 };

enum { AT_START = 0, LINK_ACTIVATED = 0, FORM_SUBMITTED = 1, FORM_AGAIN = 4, POLICY_CANCEL = 0, POLICY_ALLOW = 1 };
enum { FLAG_SHIFT = 1 << 17, FLAG_CONTROL = 1 << 18, FLAG_OPTION = 1 << 19, FLAG_COMMAND = 1 << 20 };
enum { LEFT_DOWN = 1, LEFT_UP = 2, RIGHT_DOWN = 3, RIGHT_UP = 4, MOUSE_MOVED = 5, LEFT_DRAGGED = 6, RIGHT_DRAGGED = 7, KEY_DOWN = 10, KEY_UP = 11, OTHER_DOWN = 25, OTHER_UP = 26, OTHER_DRAGGED = 27 };

#define SCHEME "toolkit-page"
#define WORLD "toolkit-web"

static id window, view, delegate, world;
static int width = 1, height = 1;
static double scale = 1;
static bool focused;

/* The page shown: its address, as a file's, and its text. */
static char *address, *text;
static size_t text_length;

void engine_prepare(void) {}
_Noreturn void engine_end(void) { _exit(0); }

typedef struct { uint8_t *message; size_t length; } Message;

static void hand_over(void *given) {
    Message *message = given;
    void *pool = objc_autoreleasePoolPush();
    web_message(message->message, message->length);
    objc_autoreleasePoolPop(pool);
    free(message->message);
    free(message);
}

/* The main queue keeps what comes before the engine's loop runs it. */
void engine_message(uint8_t *message, size_t length) {
    Message *given = malloc(sizeof *given);
    if (!given) engine_end();
    *given = (Message){message, length};
    dispatch_async_f(dispatch_get_main_queue(), given, hand_over);
}

/* The page's drawing: read again after [pause] milliseconds, which doubles while nothing changes. */
enum { SOON = 16, SELDOM = 250 };
static int pause_length = SOON;
static bool snapping, asked;
static unsigned turn;
static uint8_t *pixels, *before;
static int pixels_width, pixels_height;

static void snap(void);

static void on_turn(void *of) {
    asked = false;
    if ((unsigned)(uintptr_t)of != turn) return;
    void *pool = objc_autoreleasePoolPush();
    snap();
    objc_autoreleasePoolPop(pool);
}

static void read_after(int milliseconds) {
    asked = true;
    dispatch_after_f(dispatch_time(DISPATCH_TIME_NOW, milliseconds * (int64_t)NSEC_PER_MSEC), dispatch_get_main_queue(), (void *)(uintptr_t)++turn, on_turn);
}

/* Something may have changed what the page shows. */
static void read_soon(void) {
    if (snapping || (asked && pause_length == SOON)) {
        pause_length = SOON;
        return;
    }
    pause_length = SOON;
    read_after(0);
}

void engine_ready(void) {
    if (!snapping && !asked) read_after(pause_length);
}

/* A picture of the page came, as an NSImage; drawn in the pixels the program asked for. */
static void on_snapshot(Block *block, id image, id error) {
    (void)block, (void)error;
    snapping = false;
    if (image && web_may_send()) {
        if (pixels_width != width || pixels_height != height) {
            free(pixels);
            free(before);
            pixels = calloc((size_t)width * (size_t)height, 4);
            before = calloc((size_t)width * (size_t)height, 4);
            if (!pixels || !before) web_failed(WEB_ENDED, "out of memory");
            pixels_width = width;
            pixels_height = height;
        }
        id drawn = CALL3(id, image, "CGImageForProposedRect:context:hints:", Rect *, NULL, id, NULL, id, NULL);
        /* BGRA, premultiplied: alpha first, in a little-endian word. */
        id drawing = CGBitmapContextCreate(pixels, (size_t)width, (size_t)height, 8, (size_t)width * 4, sRGB, 2 | 2 << 12);
        if (drawn && drawing) {
            CGContextDrawImage(drawing, (Rect){0, 0, width, height}, drawn);
            size_t size = (size_t)width * (size_t)height * 4;
            if (memcmp(pixels, before, size) != 0) {
                memcpy(before, pixels, size);
                pause_length = SOON;
                web_picture(pixels, width, height, width * 4);
            } else if (pause_length < SELDOM) pause_length *= 2;
        }
        if (drawing) CGContextRelease(drawing);
    }
    /* Not while a picture waits to be taken: engine_ready goes on. */
    if (web_may_send()) read_after(pause_length);
}

static void snap(void) {
    static Block heard = {NULL, BLOCK_IS_GLOBAL, 0, (void *)on_snapshot, &BLOCK_SIZE};
    if (!heard.isa) heard.isa = dlsym(RTLD_DEFAULT, "_NSConcreteGlobalBlock");
    if (snapping || !web_may_send()) return;
    snapping = true;
    CALL2(void, view, "takeSnapshotWithConfiguration:completionHandler:", id, NULL, Block *, &heard);
}

/* [of] as a file's address, where it is one of the program's own scheme. */
static char *file_address(const char *of) {
    size_t own = strlen(SCHEME ":");
    bool page = strncmp(of, SCHEME ":", own) == 0;
    size_t room = strlen(of) + 8;
    char *to = malloc(room);
    if (!to) web_failed(WEB_ENDED, "out of memory");
    snprintf(to, room, "%s%s", page ? "file:" : "", page ? of + own : of);
    return to;
}

/* Whether [to] is a place in the page shown: its address, whatever follows a #. */
static bool in_page(const char *to) {
    size_t length = address ? strcspn(address, "#") : 0;
    return length && strncmp(to, address, length) == 0 && (to[length] == 0 || to[length] == '#');
}

static char *address_of(id action) { return file_address(characters(CALL(id, CALL(id, CALL(id, action, "request"), "URL"), "absoluteString"))); }

static void on_message(id self, SEL name, id content, id message) {
    (void)self, (void)name, (void)content;
    web_said(characters(CALL(id, message, "body")));
    read_soon();
}

/* A link leaves for the program to follow; the preview stays on its page. What a page loads into its own frames loads. */
static void on_policy(id self, SEL name, id web, id action, Block *decide) {
    (void)self, (void)name, (void)web;
    long type = CALL(long, action, "navigationType");
    id frame = CALL(id, action, "targetFrame");
    char *to = address_of(action);
    bool stays = type != FORM_SUBMITTED && type != FORM_AGAIN && (in_page(to) || (frame && !CALL(signed char, frame, "isMainFrame")));
    if (!stays && type == LINK_ACTIVATED) web_link(to);
    free(to);
    ((void (*)(Block *, long))decide->invoke)(decide, stays ? POLICY_ALLOW : POLICY_CANCEL);
}

static id on_new_window(id self, SEL name, id web, id configuration, id action, id features) {
    (void)self, (void)name, (void)web, (void)configuration, (void)features;
    if (CALL(long, action, "navigationType") == LINK_ACTIVATED) {
        char *to = address_of(action);
        web_link(to);
        free(to);
    }
    return NULL;
}

static void on_finished(id self, SEL name, id web, id navigation) {
    (void)self, (void)name, (void)web, (void)navigation;
    web_said("stands:");
    read_soon();
}

static void on_ended(id self, SEL name, id web) {
    (void)self, (void)name, (void)web;
    web_failed(WEB_ENDED, "WebKit's page process ended");
}

/* Answers the page's own address with its text, and any other with the file there. */
static void on_request(id self, SEL name, id web, id task) {
    (void)self, (void)name, (void)web;
    id url = CALL(id, CALL(id, task, "request"), "URL"), path = CALL(id, url, "path");
    char *of = file_address(characters(CALL(id, url, "absoluteString")));
    bool own = in_page(of);
    free(of);
    id data = own ? CALL2(id, objc_getClass("NSData"), "dataWithBytes:length:", const void *, text, size_t, text_length)
        : CALL1(id, objc_getClass("NSData"), "dataWithContentsOfFile:", id, path);
    if (!data) {
        CALL1(void, task, "didFailWithError:", id, CALL3(id, objc_getClass("NSError"), "errorWithDomain:code:userInfo:", id, string("NSURLErrorDomain"), long, -1100 /* no such file */, id, NULL));
        return;
    }
    const char *type = "text/html; charset=utf-8";
    if (!own) {
        id kind = CALL1(id, objc_getClass("UTType"), "typeWithFilenameExtension:", id, CALL(id, path, "pathExtension"));
        id mime = kind ? CALL(id, kind, "preferredMIMEType") : NULL;
        type = mime ? characters(mime) : "application/octet-stream";
    }
    id headers = NEW("NSMutableDictionary");
    CALL2(void, headers, "setObject:forKey:", id, string(type), id, string("Content-Type"));
    /* A script reads no file, by a request or out of a frame of one: every address of the scheme would be its own page's. */
    CALL2(void, headers, "setObject:forKey:", id, string(own ? "connect-src http: https: ws: wss: data: blob:" : "sandbox allow-scripts; connect-src http: https: ws: wss: data: blob:"), id, string("Content-Security-Policy"));
    id response = CALL4(id, CALL(id, objc_getClass("NSHTTPURLResponse"), "alloc"), "initWithURL:statusCode:HTTPVersion:headerFields:", id, url, long, 200, id, string("HTTP/1.1"), id, headers);
    CALL1(void, task, "didReceiveResponse:", id, response);
    CALL1(void, task, "didReceiveData:", id, data);
    CALL(void, task, "didFinish");
    CALL(void, response, "release");
    CALL(void, headers, "release");
}
static void on_request_stopped(id self, SEL name, id web, id task) { (void)self, (void)name, (void)web, (void)task; }

/* The page's window is on no screen: it says it is seen, and has the keyboard as the program's view has it, or WebKit would stop drawing and take no key. */
static signed char window_yes(id self, SEL name) { (void)self, (void)name; return 1; }
static signed char window_key(id self, SEL name) { (void)self, (void)name; return focused; }
static unsigned long window_seen(id self, SEL name) { (void)self, (void)name; return 1 << 1; }
/* The program's pixels are the page's, whatever screen the window would be on. */
static double window_scale(id self, SEL name) { (void)self, (void)name; return scale; }

static void notify(const char *what) {
    CALL2(void, CALL(id, objc_getClass("NSNotificationCenter"), "defaultCenter"), "postNotificationName:object:", id, string(what), id, window);
}

static void add(id class, const char *name, void *does, const char *types) { class_addMethod(class, sel_registerName(name), does, types); }

static void *need(void *library, const char *name) {
    void *found = dlsym(library, name);
    if (!found) web_failed(WEB_NO_ENGINE, name);
    return found;
}
#define FIND(library, name) *(void **)&name = need(library, #name)

_Noreturn void engine_run(void) {
    void *runtime = dlopen("/usr/lib/libobjc.A.dylib", RTLD_NOW | RTLD_GLOBAL);
    void *app = dlopen("/System/Library/Frameworks/AppKit.framework/AppKit", RTLD_NOW | RTLD_GLOBAL);
    void *web = dlopen("/System/Library/Frameworks/WebKit.framework/WebKit", RTLD_NOW | RTLD_GLOBAL);
    void *types = dlopen("/System/Library/Frameworks/UniformTypeIdentifiers.framework/UniformTypeIdentifiers", RTLD_NOW | RTLD_GLOBAL);
    if (!runtime || !app || !web || !types) web_failed(WEB_NO_ENGINE, dlerror());
    FIND(runtime, objc_getClass);
    FIND(runtime, sel_registerName);
    FIND(runtime, objc_allocateClassPair);
    FIND(runtime, objc_registerClassPair);
    FIND(runtime, class_addMethod);
    FIND(runtime, class_addProtocol);
    FIND(runtime, objc_getProtocol);
    FIND(runtime, objc_autoreleasePoolPush);
    FIND(runtime, objc_autoreleasePoolPop);
    FIND(runtime, objc_msgSend);
    FIND(app, CGColorSpaceCreateWithName);
    FIND(app, CGBitmapContextCreate);
    FIND(app, CGContextDrawImage);
    FIND(app, CGContextRelease);
    FIND(app, CGEventCreateScrollWheelEvent);
    FIND(app, CGEventSetLocation);
    FIND(app, CGEventSetFlags);
    FIND(app, CGMainDisplayID);
    FIND(app, CGDisplayPixelsHigh);
    FIND(app, CFRelease);
    sRGB = CGColorSpaceCreateWithName(*(id *)need(app, "kCGColorSpaceSRGB"));

    void *pool = objc_autoreleasePoolPush();
    id application = CALL(id, objc_getClass("NSApplication"), "sharedApplication");
    /* No icon in the Dock and no menu bar. */
    CALL1(signed char, application, "setActivationPolicy:", long, 2);

    id windows = objc_allocateClassPair(objc_getClass("NSWindow"), "ToolkitWebWindow", 0);
    add(windows, "isVisible", window_yes, "c@:");
    add(windows, "canBecomeKeyWindow", window_yes, "c@:");
    add(windows, "isKeyWindow", window_key, "c@:");
    add(windows, "isMainWindow", window_key, "c@:");
    add(windows, "occlusionState", window_seen, "Q@:");
    add(windows, "backingScaleFactor", window_scale, "d@:");
    objc_registerClassPair(windows);

    id delegates = objc_allocateClassPair(objc_getClass("NSObject"), "ToolkitWebDelegate", 0);
    static const char *const protocols[] = {"WKScriptMessageHandler", "WKURLSchemeHandler", "WKNavigationDelegate", "WKUIDelegate"};
    for (int i = 0; i < 4; i++) {
        id protocol = objc_getProtocol(protocols[i]);
        if (protocol) class_addProtocol(delegates, protocol);
    }
    add(delegates, "userContentController:didReceiveScriptMessage:", on_message, "v@:@@");
    add(delegates, "webView:decidePolicyForNavigationAction:decisionHandler:", on_policy, "v@:@@@?");
    add(delegates, "webView:createWebViewWithConfiguration:forNavigationAction:windowFeatures:", on_new_window, "@@:@@@@");
    add(delegates, "webView:didFinishNavigation:", on_finished, "v@:@@");
    add(delegates, "webViewWebContentProcessDidTerminate:", on_ended, "v@:@");
    add(delegates, "webView:startURLSchemeTask:", on_request, "v@:@@");
    add(delegates, "webView:stopURLSchemeTask:", on_request_stopped, "v@:@@");
    objc_registerClassPair(delegates);
    delegate = NEW("ToolkitWebDelegate");

    /* Nothing kept: no cookies, no cache, no history on the disk. */
    id configuration = NEW("WKWebViewConfiguration");
    CALL1(void, configuration, "setWebsiteDataStore:", id, CALL(id, objc_getClass("WKWebsiteDataStore"), "nonPersistentDataStore"));
    CALL2(void, configuration, "setURLSchemeHandler:forURLScheme:", id, delegate, id, string(SCHEME));
    id content = CALL(id, configuration, "userContentController");
    world = CALL(id, CALL1(id, objc_getClass("WKContentWorld"), "worldWithName:", id, string(WORLD)), "retain");
    CALL3(void, content, "addScriptMessageHandler:contentWorld:name:", id, delegate, id, world, id, string("toolkit"));
    char *script = web_script("(text) => webkit.messageHandlers.toolkit.postMessage(text)");
    /* The engine's own menu never opens, whatever the page does with the click. */
    static const char *const menu = "addEventListener('contextmenu', (event) => event.preventDefault());";
    const char *const scripts[] = {script, menu};
    for (int i = 0; i < 2; i++)
        CALL1(void, content, "addUserScript:", id, CALL4(id, CALL(id, objc_getClass("WKUserScript"), "alloc"), "initWithSource:injectionTime:forMainFrameOnly:inContentWorld:",
            id, string(scripts[i]), long, AT_START, signed char, 0, id, world));
    free(script);

    Rect frame = {0, 0, 1, 1};
    window = CALL4(id, CALL(id, objc_getClass("ToolkitWebWindow"), "alloc"), "initWithContentRect:styleMask:backing:defer:", Rect, frame, unsigned long, 0 /* no border */, unsigned long, 2 /* buffered */, signed char, 0);
    view = CALL2(id, CALL(id, objc_getClass("WKWebView"), "alloc"), "initWithFrame:configuration:", Rect, frame, id, configuration);
    if (!window || !view) web_failed(WEB_NO_DISPLAY, "macOS made no web view");
    CALL1(void, view, "setNavigationDelegate:", id, delegate);
    CALL1(void, view, "setUIDelegate:", id, delegate);
    CALL1(void, window, "setContentView:", id, view);
    CALL1(signed char, window, "makeFirstResponder:", id, view);
    CALL(void, configuration, "release");
    objc_autoreleasePoolPop(pool);
    CALL(void, application, "run");
    exit(0);
}

void engine_size(int w, int h, float by) {
    width = w < 1 ? 1 : w;
    height = h < 1 ? 1 : h;
    double now = by > 0 ? by : 1;
    bool scaled = now != scale;
    scale = now;
    CALL1(void, window, "setContentSize:", Point, ((Point){width / scale, height / scale}));
    if (scaled) notify("NSWindowDidChangeBackingPropertiesNotification");
    read_soon();
}

void engine_show(const char *at, const char *given, size_t length) {
    char *copied = malloc(length + 1);
    if (!copied) web_failed(WEB_ENDED, "out of memory");
    memcpy(copied, given, length + 1);
    free(text);
    text = copied;
    text_length = length;
    free(address);
    address = strdup(at);
    size_t room = strlen(at) + sizeof SCHEME + 1;
    char *own = malloc(room);
    if (!own) web_failed(WEB_ENDED, "out of memory");
    snprintf(own, room, SCHEME "%s", strncmp(at, "file:", 5) == 0 ? at + 4 : at);
    id url = CALL1(id, objc_getClass("NSURL"), "URLWithString:", id, string(own));
    free(own);
    if (!url) web_failed(WEB_ENDED, "macOS takes no such address");
    CALL1(id, view, "loadRequest:", id, CALL1(id, objc_getClass("NSURLRequest"), "requestWithURL:", id, url));
}

static unsigned long flags_of(int modifiers) {
    return (modifiers & WEB_SHIFT ? FLAG_SHIFT : 0ul) | (modifiers & WEB_CTRL ? FLAG_CONTROL : 0ul) | (modifiers & WEB_ALT ? FLAG_OPTION : 0ul) | (modifiers & WEB_META ? FLAG_COMMAND : 0ul);
}
static double now(void) { return CALL(double, CALL(id, objc_getClass("NSProcessInfo"), "processInfo"), "systemUptime"); }

/* A place in the page as its window counts it: points, from the lower left. */
static Point place(float x, float y) { return (Point){x / scale, (height - y) / scale}; }

void engine_mouse(int what, int button, int clicks, int modifiers, int held, float x, float y) {
    (void)clicks;
    /* WebKit takes the count of a click from its event: presses in one place within the person's double-click time. */
    static double pressed_at;
    static float pressed_x, pressed_y;
    static int pressed_button;
    static long count = 1;
    if (what == WEB_LEAVE) x = y = -1;
    if (what == WEB_DOWN) {
        double at = now();
        bool again = button == pressed_button && at - pressed_at <= CALL(double, objc_getClass("NSEvent"), "doubleClickInterval") && fabsf(x - pressed_x) <= 4 * scale && fabsf(y - pressed_y) <= 4 * scale;
        count = again ? count + 1 : 1;
        pressed_at = at;
        pressed_x = x;
        pressed_y = y;
        pressed_button = button;
    }
    unsigned long type;
    const char *takes;
    if (what == WEB_DOWN || what == WEB_UP) {
        bool down = what == WEB_DOWN;
        type = button == 1 ? (down ? LEFT_DOWN : LEFT_UP) : button == 3 ? (down ? RIGHT_DOWN : RIGHT_UP) : down ? OTHER_DOWN : OTHER_UP;
        takes = button == 1 ? (down ? "mouseDown:" : "mouseUp:") : button == 3 ? (down ? "rightMouseDown:" : "rightMouseUp:") : down ? "otherMouseDown:" : "otherMouseUp:";
    } else {
        type = held & 1 ? LEFT_DRAGGED : held & 4 ? RIGHT_DRAGGED : held & 2 ? OTHER_DRAGGED : MOUSE_MOVED;
        takes = held & 1 ? "mouseDragged:" : held & 4 ? "rightMouseDragged:" : held & 2 ? "otherMouseDragged:" : "mouseMoved:";
    }
    bool moved = what == WEB_MOVE || what == WEB_LEAVE;
    id event = ((id(*)(id, SEL, unsigned long, Point, unsigned long, double, long, id, long, long, float))objc_msgSend)(
        objc_getClass("NSEvent"), sel_registerName("mouseEventWithType:location:modifierFlags:timestamp:windowNumber:context:eventNumber:clickCount:pressure:"),
        type, place(x, y), flags_of(modifiers), now(), CALL(long, window, "windowNumber"), NULL, 0, moved ? 0 : count, what == WEB_DOWN ? 1 : 0);
    if (event) CALL1(void, view, takes, id, event);
    read_soon();
}

void engine_wheel(int modifiers, float x, float y, float across, float down) {
    static double left_across, left_down;
    left_across -= across / scale;
    left_down -= down / scale;
    int32_t steps_across = (int32_t)left_across, steps_down = (int32_t)left_down;
    left_across -= steps_across;
    left_down -= steps_down;
    if (!steps_across && !steps_down) return;
    id event = CGEventCreateScrollWheelEvent(NULL, 0 /* pixels */, 2, steps_down, steps_across);
    if (!event) return;
    /* An event of no window says where it is on the screen, from its lower left: the page's place, said as that. */
    Point at = place(x, y);
    at.y = (double)CGDisplayPixelsHigh(CGMainDisplayID()) - at.y;
    CGEventSetLocation(event, at);
    CGEventSetFlags(event, flags_of(modifiers));
    id given = CALL1(id, objc_getClass("NSEvent"), "eventWithCGEvent:", id, event);
    if (given) CALL1(void, view, "scrollWheel:", id, given);
    CFRelease(event);
    read_soon();
}

/* The Mac's codes of the keys, by the DOM's names of them (its `code`). */
static const struct { const char *name; uint16_t code; } KEYS[] = {
    {"KeyA", 0}, {"KeyS", 1}, {"KeyD", 2}, {"KeyF", 3}, {"KeyH", 4}, {"KeyG", 5}, {"KeyZ", 6}, {"KeyX", 7}, {"KeyC", 8}, {"KeyV", 9}, {"KeyB", 11},
    {"KeyQ", 12}, {"KeyW", 13}, {"KeyE", 14}, {"KeyR", 15}, {"KeyY", 16}, {"KeyT", 17}, {"Digit1", 18}, {"Digit2", 19}, {"Digit3", 20}, {"Digit4", 21},
    {"Digit6", 22}, {"Digit5", 23}, {"Equal", 24}, {"Digit9", 25}, {"Digit7", 26}, {"Minus", 27}, {"Digit8", 28}, {"Digit0", 29}, {"BracketRight", 30},
    {"KeyO", 31}, {"KeyU", 32}, {"BracketLeft", 33}, {"KeyI", 34}, {"KeyP", 35}, {"Enter", 36}, {"KeyL", 37}, {"KeyJ", 38}, {"Quote", 39}, {"KeyK", 40},
    {"Semicolon", 41}, {"Backslash", 42}, {"Comma", 43}, {"Slash", 44}, {"KeyN", 45}, {"KeyM", 46}, {"Period", 47}, {"Tab", 48}, {"Space", 49},
    {"Backquote", 50}, {"Backspace", 51}, {"Escape", 53}, {"NumpadEnter", 76}, {"Home", 115}, {"PageUp", 116}, {"Delete", 117}, {"End", 119},
    {"PageDown", 121}, {"ArrowLeft", 123}, {"ArrowRight", 124}, {"ArrowDown", 125}, {"ArrowUp", 126},
};

/* What the keys that type nothing say of themselves in an event: AppKit's own characters. */
static const struct { const char *name, *says; } SAYS[] = {
    {"Enter", "\r"}, {"Tab", "\t"}, {"Backspace", "\x7f"}, {"Escape", "\x1b"}, {"ArrowUp", "\xef\x9c\x80"}, {"ArrowDown", "\xef\x9c\x81"}, {"ArrowLeft", "\xef\x9c\x82"},
    {"ArrowRight", "\xef\x9c\x83"}, {"Delete", "\xef\x9c\xa8"}, {"Home", "\xef\x9c\xa9"}, {"End", "\xef\x9c\xab"}, {"PageUp", "\xef\x9c\xac"}, {"PageDown", "\xef\x9c\xad"},
};

void engine_key(bool down, int modifiers, bool repeated, int virtual_key, const char *code, const char *key, const char *typed) {
    /* An app's Edit menu is what these are on a Mac, and this program has none. */
    if (modifiers & WEB_META) {
        const char *does = virtual_key == 'A' ? "selectAll:" : virtual_key == 'C' ? "copy:" : virtual_key == 'X' ? "cut:" : virtual_key == 'V' ? "paste:" : NULL;
        if (down && does) CALL1(void, view, does, id, NULL);
        if (down && virtual_key == 'Z') CALL(void, CALL(id, view, "undoManager"), modifiers & WEB_SHIFT ? "redo" : "undo");
        if (does || virtual_key == 'Z') {
            read_soon();
            return;
        }
    }
    int mac = -1;
    for (size_t i = 0; i < sizeof KEYS / sizeof *KEYS; i++)
        if (strcmp(KEYS[i].name, code) == 0) mac = KEYS[i].code;
    const char *says = *typed ? typed : key;
    bool known = *typed != 0;
    for (size_t i = 0; i < sizeof SAYS / sizeof *SAYS; i++)
        if (strcmp(SAYS[i].name, key) == 0) {
            says = SAYS[i].says;
            known = true;
        }
    /* A modifier by itself, which its keys' own events tell of. */
    if (!known && strlen(key) > 4) return;
    id event = ((id(*)(id, SEL, unsigned long, Point, unsigned long, double, long, id, id, id, signed char, unsigned short))objc_msgSend)(
        objc_getClass("NSEvent"), sel_registerName("keyEventWithType:location:modifierFlags:timestamp:windowNumber:context:characters:charactersIgnoringModifiers:isARepeat:keyCode:"),
        down ? KEY_DOWN : KEY_UP, (Point){0, 0}, flags_of(modifiers), now(), CALL(long, window, "windowNumber"), NULL, string(says), string(says), repeated, (unsigned short)(mac < 0 ? 0xff : mac));
    if (event) CALL1(void, view, down ? "keyDown:" : "keyUp:", id, event);
    read_soon();
}

void engine_focus(bool now) {
    if (now == focused) return;
    focused = now;
    notify(now ? "NSWindowDidBecomeKeyNotification" : "NSWindowDidResignKeyNotification");
    read_soon();
}

void engine_script(const char *script) {
    CALL4(void, view, "evaluateJavaScript:inFrame:inContentWorld:completionHandler:", id, string(script), id, NULL, id, world, id, NULL);
    read_soon();
}
