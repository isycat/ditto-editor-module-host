/*
 * toolkit-web on Windows: WebView2, the system's own Edge (Windows 11 has it; WebView2Loader.dll beside this program
 * finds it), its page composed into a visual no window shows and read back by Windows.Graphics.Capture as it changes.
 * What the person does in the program's view is sent to it: the pointer through WebView2's own SendMouseInput, the keys
 * through the DevTools protocol's Input domain, as it takes keys from a window alone otherwise.
 */
#define COBJMACROS
#define CINTERFACE
#define WIN32_LEAN_AND_MEAN
#include <windows.h>
#include <objbase.h>
#include <d3d11.h>
#include <dxgi.h>
#include <roapi.h>
#include <shlwapi.h>
#include <winstring.h>
#include "WebView2.h"
#include "web.h"

#include <math.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>

/*
 * Windows' own interfaces with no C header in the build: each method by its place in its interface, as the system's
 * metadata orders them (a runtime class's first is 6, after IUnknown's three and IInspectable's three).
 */
typedef struct { void **methods; } Object;
#define METHOD(object, place, ...) ((HRESULT(STDMETHODCALLTYPE *)(Object *, ##__VA_ARGS__))((object)->methods[place]))
#define GUID_OF(name, a, b, c, ...) static const GUID name = {a, b, c, {__VA_ARGS__}}

GUID_OF(IID_Compositor, 0xb403ca50, 0x7f8c, 0x4e83, 0x98, 0x5f, 0xcc, 0x45, 0x06, 0x00, 0x36, 0xd8);
GUID_OF(IID_Visual, 0x117e202d, 0xa859, 0x4c89, 0x87, 0x3b, 0xc2, 0xaa, 0x56, 0x67, 0x88, 0xe3);
GUID_OF(IID_ItemStatics, 0xa87ebea5, 0x457c, 0x5788, 0xab, 0x47, 0x0c, 0xf1, 0xd3, 0x63, 0x7e, 0x74);
GUID_OF(IID_PoolStatics, 0x7784056a, 0x67aa, 0x4d53, 0xae, 0x54, 0x10, 0x88, 0xd5, 0xa8, 0xca, 0x21);
GUID_OF(IID_Session2, 0x2c39ae40, 0x7d2e, 0x5044, 0x80, 0x4e, 0x8b, 0x67, 0x99, 0xd4, 0xcf, 0x9e);
GUID_OF(IID_DxgiAccess, 0xa9b3d012, 0x3df2, 0x4ee3, 0xb8, 0xd1, 0x86, 0x95, 0xf4, 0x57, 0xd3, 0xc1);
GUID_OF(IID_FrameArrived, 0x51a947f7, 0x79cf, 0x5a3e, 0xa3, 0xa5, 0x12, 0x89, 0xcf, 0xa6, 0xdf, 0xe8);
GUID_OF(IID_IDXGIDeviceOwn, 0x54ec77fa, 0x1377, 0x44e6, 0x8c, 0x32, 0x88, 0xfd, 0x5f, 0x44, 0xc8, 0x4c);
GUID_OF(IID_TextureOwn, 0x6f15aaf2, 0xd208, 0x4e89, 0x9a, 0xb4, 0x48, 0x95, 0x35, 0xd3, 0x4f, 0x9c);
GUID_OF(IID_UnknownOwn, 0x00000000, 0x0000, 0x0000, 0xc0, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x46);

enum { COMPOSITOR_CREATE_CONTAINER = 9, VISUAL_PUT_SIZE = 36, CONTAINER_CHILDREN = 6, CHILDREN_ADD = 9, STATICS_CREATE = 6, ITEM_FROM_VISUAL = 6 };
enum { POOL_RECREATE = 6, POOL_NEXT = 7, POOL_ARRIVED = 8, POOL_SESSION = 10, SESSION_START = 6, SESSION_PUT_CURSOR = 7 };
enum { FRAME_SURFACE = 6, FRAME_SIZE = 8, CLOSABLE_CLOSE = 6, ACCESS_GET = 3 };
enum { BGRA8 = 87, POOL_FRAMES = 2 };
GUID_OF(IID_Closable, 0x30d5a829, 0x7fa4, 0x4026, 0x83, 0xbb, 0xd7, 0x5b, 0xae, 0x4e, 0xa9, 0x9e);

typedef struct { int32_t width, height; } Size;
typedef struct { float x, y; } Vector;
typedef struct { DWORD size; int thread, apartment; } QueueOptions;

HRESULT WINAPI CreateDispatcherQueueController(QueueOptions options, Object **controller);
HRESULT WINAPI CreateDirect3D11DeviceFromDXGIDevice(IDXGIDevice *device, Object **graphics);

static void release(void *object) {
    if (object) IUnknown_Release((IUnknown *)object);
}

/* The window the engine's messages come to, shown on no screen: the page's parent, and where the input's thread posts. */
static HWND window;
static HANDLE started;
static ICoreWebView2Environment10 *environment;
static ICoreWebView2Controller3 *controller;
static ICoreWebView2CompositionController *composition;
static ICoreWebView2 *page;

/* The visual captured, and the one in it the engine composes the page into. */
static Object *visual, *paged;
static Object *graphics, *pool, *session;
static ID3D11Device *device;
static ID3D11DeviceContext *context;

static int width = 1, height = 1;
static double scale = 1;

/* The newest picture, copied where the processor reads it, and whether it was sent. */
static ID3D11Texture2D *staging;
static D3D11_TEXTURE2D_DESC staged;
static Size drawn;
static bool fresh;

/* The page shown: its address as the engine writes it, and its text. */
static wchar_t *address;
static char *text;
static size_t text_length;
static bool opening;

static void fail(int why, const char *what, HRESULT result) {
    char said[160];
    snprintf(said, sizeof said, "%s (0x%08lx)", what, (unsigned long)result);
    web_failed(why, said);
}
static void need(HRESULT result, const char *what) {
    if (FAILED(result)) fail(WEB_ENDED, what, result);
}

static wchar_t *wide(const char *from) {
    int length = MultiByteToWideChar(CP_UTF8, 0, from, -1, NULL, 0);
    wchar_t *to = malloc((size_t)length * sizeof *to);
    if (!to) web_failed(WEB_ENDED, "out of memory");
    MultiByteToWideChar(CP_UTF8, 0, from, -1, to, length);
    return to;
}
static char *narrow(const wchar_t *from) {
    int length = WideCharToMultiByte(CP_UTF8, 0, from, -1, NULL, 0, NULL, NULL);
    char *to = malloc((size_t)length);
    if (!to) web_failed(WEB_ENDED, "out of memory");
    WideCharToMultiByte(CP_UTF8, 0, from, -1, to, length, NULL, NULL);
    return to;
}

/*
 * A handler of the engine's or the system's: each has the one method Invoke after IUnknown's, of two arguments a register
 * holds (the sender and what it says, or a result and what was made). All live as long as the program.
 */
typedef struct {
    void **methods;
    const GUID *kind;
    HRESULT (*heard)(void *first, void *second);
} Handler;

static HRESULT STDMETHODCALLTYPE handler_query(Handler *this, REFIID wanted, void **found) {
    bool own = IsEqualGUID(wanted, this->kind) || IsEqualGUID(wanted, &IID_UnknownOwn);
    *found = own ? this : NULL;
    return own ? S_OK : E_NOINTERFACE;
}
static ULONG STDMETHODCALLTYPE handler_count(Handler *this) { (void)this; return 1; }
static HRESULT STDMETHODCALLTYPE handler_invoke(Handler *this, void *first, void *second) { return this->heard(first, second); }
static void *handler_methods[] = {(void *)handler_query, (void *)handler_count, (void *)handler_count, (void *)handler_invoke};

#define HANDLER(name, kind) \
    static HRESULT name(void *, void *); \
    static Handler name##_handler = {handler_methods, &kind, name}

/* The page's address without what follows a #. */
static size_t bare(const wchar_t *of) { return wcscspn(of, L"#"); }
static bool in_page(const wchar_t *to) { return address && bare(to) == bare(address) && wcsncmp(to, address, bare(to)) == 0; }

static void link_out(const wchar_t *to) {
    char *said = narrow(to);
    web_link(said);
    free(said);
}

/* The preview stays on its page: a link the person follows leaves for the program, anything else goes nowhere. */
HANDLER(navigating, IID_ICoreWebView2NavigationStartingEventHandler);
static HRESULT navigating(void *sender, void *said) {
    (void)sender;
    ICoreWebView2NavigationStartingEventArgs *event = said;
    LPWSTR to = NULL;
    if (FAILED(ICoreWebView2NavigationStartingEventArgs_get_Uri(event, &to)) || !to) return S_OK;
    if (opening) {
        opening = false;
        free(address);
        address = _wcsdup(to);
    } else if (!in_page(to)) {
        BOOL person = FALSE;
        ICoreWebView2NavigationStartingEventArgs_get_IsUserInitiated(event, &person);
        ICoreWebView2NavigationStartingEventArgs_put_Cancel(event, TRUE);
        if (person) link_out(to);
    }
    CoTaskMemFree(to);
    return S_OK;
}

/* The page's own address is answered with the text the program gave, not the file's. */
HANDLER(requested, IID_ICoreWebView2WebResourceRequestedEventHandler);
static HRESULT requested(void *sender, void *said) {
    (void)sender;
    ICoreWebView2WebResourceRequestedEventArgs *event = said;
    ICoreWebView2WebResourceRequest *request = NULL;
    LPWSTR of = NULL;
    if (FAILED(ICoreWebView2WebResourceRequestedEventArgs_get_Request(event, &request))) return S_OK;
    if (SUCCEEDED(ICoreWebView2WebResourceRequest_get_Uri(request, &of)) && of && in_page(of)) {
        IStream *stream = SHCreateMemStream((const BYTE *)text, (UINT)text_length);
        ICoreWebView2WebResourceResponse *response = NULL;
        if (SUCCEEDED(ICoreWebView2Environment10_CreateWebResourceResponse(environment, stream, 200, L"OK", L"Content-Type: text/html; charset=utf-8", &response)))
            ICoreWebView2WebResourceRequestedEventArgs_put_Response(event, response);
        release(response);
        release(stream);
    }
    CoTaskMemFree(of);
    release(request);
    return S_OK;
}

HANDLER(navigated, IID_ICoreWebView2NavigationCompletedEventHandler);
static HRESULT navigated(void *sender, void *said) {
    (void)sender, (void)said;
    web_said("stands:");
    return S_OK;
}

HANDLER(messaged, IID_ICoreWebView2WebMessageReceivedEventHandler);
static HRESULT messaged(void *sender, void *said) {
    (void)sender;
    LPWSTR what = NULL;
    if (SUCCEEDED(ICoreWebView2WebMessageReceivedEventArgs_TryGetWebMessageAsString((ICoreWebView2WebMessageReceivedEventArgs *)said, &what)) && what) {
        char *message = narrow(what);
        web_said(message);
        free(message);
    }
    CoTaskMemFree(what);
    return S_OK;
}

/* What would open a window of the engine's own does not. */
HANDLER(new_window, IID_ICoreWebView2NewWindowRequestedEventHandler);
static HRESULT new_window(void *sender, void *said) {
    (void)sender;
    ICoreWebView2NewWindowRequestedEventArgs *event = said;
    BOOL person = FALSE;
    LPWSTR to = NULL;
    ICoreWebView2NewWindowRequestedEventArgs_put_Handled(event, TRUE);
    ICoreWebView2NewWindowRequestedEventArgs_get_IsUserInitiated(event, &person);
    if (person && SUCCEEDED(ICoreWebView2NewWindowRequestedEventArgs_get_Uri(event, &to)) && to) link_out(to);
    CoTaskMemFree(to);
    return S_OK;
}

HANDLER(downloading, IID_ICoreWebView2DownloadStartingEventHandler);
static HRESULT downloading(void *sender, void *said) {
    (void)sender;
    ICoreWebView2DownloadStartingEventArgs_put_Cancel((ICoreWebView2DownloadStartingEventArgs *)said, TRUE);
    return S_OK;
}

HANDLER(permission, IID_ICoreWebView2PermissionRequestedEventHandler);
static HRESULT permission(void *sender, void *said) {
    (void)sender;
    ICoreWebView2PermissionRequestedEventArgs_put_State((ICoreWebView2PermissionRequestedEventArgs *)said, COREWEBVIEW2_PERMISSION_STATE_DENY);
    return S_OK;
}

HANDLER(process_ended, IID_ICoreWebView2ProcessFailedEventHandler);
static HRESULT process_ended(void *sender, void *said) {
    (void)sender;
    COREWEBVIEW2_PROCESS_FAILED_KIND kind;
    if (FAILED(ICoreWebView2ProcessFailedEventArgs_get_ProcessFailedKind((ICoreWebView2ProcessFailedEventArgs *)said, &kind))) return S_OK;
    /* The engine starts its other processes (the graphics', a frame's) again itself. */
    if (kind == COREWEBVIEW2_PROCESS_FAILED_KIND_BROWSER_PROCESS_EXITED) web_failed(WEB_ENDED, "WebView2's browser process ended");
    if (kind == COREWEBVIEW2_PROCESS_FAILED_KIND_RENDER_PROCESS_EXITED) web_failed(WEB_ENDED, "WebView2's page process ended");
    return S_OK;
}

/* Sends the newest picture. */
static void send_picture(void) {
    if (!fresh || !web_may_send()) return;
    D3D11_MAPPED_SUBRESOURCE mapped;
    need(ID3D11DeviceContext_Map(context, (ID3D11Resource *)staging, 0, D3D11_MAP_READ, 0, &mapped), "the page's picture could not be read");
    fresh = false;
    web_picture(mapped.pData, drawn.width, drawn.height, (int)mapped.RowPitch);
    ID3D11DeviceContext_Unmap(context, (ID3D11Resource *)staging, 0);
}

void engine_ready(void) { send_picture(); }

/* Copies [frame]'s picture where the processor reads it. */
static void copy(Object *frame) {
    Object *surface = NULL, *access = NULL;
    ID3D11Texture2D *texture = NULL;
    Size size = {0, 0};
    METHOD(frame, FRAME_SIZE, Size *)(frame, &size);
    if (SUCCEEDED(METHOD(frame, FRAME_SURFACE, Object **)(frame, &surface)) &&
        SUCCEEDED(IUnknown_QueryInterface((IUnknown *)surface, &IID_DxgiAccess, (void **)&access)) &&
        SUCCEEDED(METHOD(access, ACCESS_GET, REFIID, void **)(access, &IID_TextureOwn, (void **)&texture))) {
        D3D11_TEXTURE2D_DESC of;
        ID3D11Texture2D_GetDesc(texture, &of);
        if (!staging || staged.Width != of.Width || staged.Height != of.Height) {
            release(staging);
            staging = NULL;
            of.MipLevels = of.ArraySize = 1;
            of.Usage = D3D11_USAGE_STAGING;
            of.BindFlags = 0;
            of.CPUAccessFlags = D3D11_CPU_ACCESS_READ;
            of.MiscFlags = 0;
            need(ID3D11Device_CreateTexture2D(device, &of, NULL, &staging), "the page's picture has no memory");
            staged = of;
        }
        ID3D11DeviceContext_CopyResource(context, (ID3D11Resource *)staging, (ID3D11Resource *)texture);
        drawn.width = min(size.width, (int32_t)staged.Width);
        drawn.height = min(size.height, (int32_t)staged.Height);
        fresh = drawn.width > 0 && drawn.height > 0;
    }
    release(texture);
    release(access);
    release(surface);
}

static void close_object(Object *object) {
    Object *closable = NULL;
    if (SUCCEEDED(IUnknown_QueryInterface((IUnknown *)object, &IID_Closable, (void **)&closable))) METHOD(closable, CLOSABLE_CLOSE)(closable);
    release(closable);
    release(object);
}

HANDLER(arrived, IID_FrameArrived);
static HRESULT arrived(void *sender, void *said) {
    (void)said;
    Object *from = sender, *frame = NULL;
    /* Each is taken as it comes, sent or not: a frame left in the pool would keep the page's last change out of it. */
    while (SUCCEEDED(METHOD(from, POOL_NEXT, Object **)(from, &frame)) && frame) {
        copy(frame);
        close_object(frame);
        frame = NULL;
    }
    send_picture();
    return S_OK;
}

static Object *factory(const wchar_t *class, const GUID *kind) {
    HSTRING name = NULL;
    Object *found = NULL;
    need(WindowsCreateString(class, (UINT32)wcslen(class), &name), "Windows made no string");
    HRESULT result = RoGetActivationFactory(name, kind, (void **)&found);
    WindowsDeleteString(name);
    if (FAILED(result)) fail(WEB_NO_DISPLAY, "Windows has no screen capture", result);
    return found;
}

/* Where the page is composed: a visual in no window. */
static void compose(void) {
    /* A compositor works on a thread with a dispatcher queue, which this thread's messages run. */
    Object *queue = NULL;
    need(CreateDispatcherQueueController((QueueOptions){sizeof(QueueOptions), 2 /* this thread */, 0 /* its apartment as it is */}, &queue), "Windows made no dispatcher queue");
    static const wchar_t class[] = L"Windows.UI.Composition.Compositor";
    HSTRING name = NULL;
    IInspectable *made = NULL;
    Object *compositor = NULL, *container = NULL, *children = NULL;
    need(WindowsCreateString(class, (UINT32)wcslen(class), &name), "Windows made no string");
    HRESULT result = RoActivateInstance(name, &made);
    WindowsDeleteString(name);
    if (FAILED(result)) fail(WEB_NO_DISPLAY, "Windows made no compositor", result);
    need(IUnknown_QueryInterface((IUnknown *)made, &IID_Compositor, (void **)&compositor), "Windows' compositor is another");
    for (int i = 0; i < 2; i++) {
        release(container);
        need(METHOD(compositor, COMPOSITOR_CREATE_CONTAINER, Object **)(compositor, &container), "Windows made no visual");
        need(IUnknown_QueryInterface((IUnknown *)container, &IID_Visual, (void **)(i ? &visual : &paged)), "Windows' visual is another");
    }
    need(METHOD(container, CONTAINER_CHILDREN, Object **)(container, &children), "Windows' visual holds no other");
    need(METHOD(children, CHILDREN_ADD, Object *)(children, paged), "Windows' visual holds no other");
    release(children);
    release(container);
}

/* Reads the page's visual from now on. */
static void capture(void) {
    static const D3D_DRIVER_TYPE kinds[] = {D3D_DRIVER_TYPE_HARDWARE, D3D_DRIVER_TYPE_WARP};
    HRESULT result = E_FAIL;
    for (int i = 0; i < 2 && FAILED(result); i++)
        result = D3D11CreateDevice(NULL, kinds[i], NULL, D3D11_CREATE_DEVICE_BGRA_SUPPORT, NULL, 0, D3D11_SDK_VERSION, &device, NULL, &context);
    if (FAILED(result)) fail(WEB_NO_DISPLAY, "Direct3D has no device", result);
    IDXGIDevice *dxgi = NULL;
    need(ID3D11Device_QueryInterface(device, &IID_IDXGIDeviceOwn, (void **)&dxgi), "Direct3D's device is no DXGI one");
    need(CreateDirect3D11DeviceFromDXGIDevice(dxgi, &graphics), "Windows took no Direct3D device");
    release(dxgi);

    Object *items = factory(L"Windows.Graphics.Capture.GraphicsCaptureItem", &IID_ItemStatics), *item = NULL;
    result = METHOD(items, ITEM_FROM_VISUAL, Object *, Object **)(items, visual, &item);
    if (FAILED(result)) fail(WEB_NO_DISPLAY, "Windows does not capture the page", result);
    Object *pools = factory(L"Windows.Graphics.Capture.Direct3D11CaptureFramePool", &IID_PoolStatics);
    need(METHOD(pools, STATICS_CREATE, Object *, int, int32_t, Size, Object **)(pools, graphics, BGRA8, POOL_FRAMES, (Size){width, height}, &pool), "Windows made no frame pool");
    EventRegistrationToken token;
    need(METHOD(pool, POOL_ARRIVED, void *, EventRegistrationToken *)(pool, &arrived_handler, &token), "Windows tells of no frame");
    need(METHOD(pool, POOL_SESSION, Object *, Object **)(pool, item, &session), "Windows made no capture session");
    Object *cursor = NULL;
    /* The person's pointer is the program's to draw. */
    if (SUCCEEDED(IUnknown_QueryInterface((IUnknown *)session, &IID_Session2, (void **)&cursor))) METHOD(cursor, SESSION_PUT_CURSOR, boolean)(cursor, 0);
    release(cursor);
    need(METHOD(session, SESSION_START)(session), "Windows started no capture");
    release(items);
    release(item);
    release(pools);
}

/* What a browser's window has that a view does not, off. */
static void settle(void) {
    ICoreWebView2Settings *settings = NULL;
    ICoreWebView2Settings3 *keys = NULL;
    need(ICoreWebView2_get_Settings(page, &settings), "WebView2 has no settings");
    ICoreWebView2Settings_put_AreDefaultScriptDialogsEnabled(settings, FALSE);
    ICoreWebView2Settings_put_AreDefaultContextMenusEnabled(settings, FALSE);
    ICoreWebView2Settings_put_AreDevToolsEnabled(settings, FALSE);
    ICoreWebView2Settings_put_IsStatusBarEnabled(settings, FALSE);
    ICoreWebView2Settings_put_IsZoomControlEnabled(settings, FALSE);
    ICoreWebView2Settings_put_IsBuiltInErrorPageEnabled(settings, FALSE);
    if (SUCCEEDED(ICoreWebView2Settings_QueryInterface(settings, &IID_ICoreWebView2Settings3, (void **)&keys))) ICoreWebView2Settings3_put_AreBrowserAcceleratorKeysEnabled(keys, FALSE);
    release(keys);
    release(settings);
}

/* The page's script is in place for every page from now on: the first may come. */
HANDLER(scripted, IID_ICoreWebView2AddScriptToExecuteOnDocumentCreatedCompletedHandler);
static HRESULT scripted(void *result, void *id) {
    (void)id;
    need((HRESULT)(intptr_t)result, "WebView2 took no script");
    SetEvent(started);
    return S_OK;
}

HANDLER(controlled, IID_ICoreWebView2CreateCoreWebView2CompositionControllerCompletedHandler);
static HRESULT controlled(void *result, void *made) {
    if (FAILED((HRESULT)(intptr_t)result)) fail(WEB_ENDED, "WebView2 did not start", (HRESULT)(intptr_t)result);
    composition = made;
    ICoreWebView2CompositionController_AddRef(composition);
    need(ICoreWebView2CompositionController_QueryInterface(composition, &IID_ICoreWebView2Controller3, (void **)&controller), "WebView2 is too old");
    need(ICoreWebView2Controller3_get_CoreWebView2(controller, &page), "WebView2 has no page");
    settle();
    /* The program's pixels are the page's, whatever screen this window would be on (engine_size). */
    ICoreWebView2Controller3_put_BoundsMode(controller, COREWEBVIEW2_BOUNDS_MODE_USE_RAW_PIXELS);
    ICoreWebView2Controller3_put_ShouldDetectMonitorScaleChanges(controller, FALSE);
    need(ICoreWebView2CompositionController_put_RootVisualTarget(composition, (IUnknown *)paged), "WebView2 took no visual");

    EventRegistrationToken token;
    ICoreWebView2_4 *downloads = NULL;
    ICoreWebView2_add_NavigationStarting(page, (ICoreWebView2NavigationStartingEventHandler *)&navigating_handler, &token);
    ICoreWebView2_add_NavigationCompleted(page, (ICoreWebView2NavigationCompletedEventHandler *)&navigated_handler, &token);
    ICoreWebView2_add_WebMessageReceived(page, (ICoreWebView2WebMessageReceivedEventHandler *)&messaged_handler, &token);
    ICoreWebView2_add_NewWindowRequested(page, (ICoreWebView2NewWindowRequestedEventHandler *)&new_window_handler, &token);
    ICoreWebView2_add_PermissionRequested(page, (ICoreWebView2PermissionRequestedEventHandler *)&permission_handler, &token);
    ICoreWebView2_add_ProcessFailed(page, (ICoreWebView2ProcessFailedEventHandler *)&process_ended_handler, &token);
    ICoreWebView2_add_WebResourceRequested(page, (ICoreWebView2WebResourceRequestedEventHandler *)&requested_handler, &token);
    need(ICoreWebView2_AddWebResourceRequestedFilter(page, L"file://*", COREWEBVIEW2_WEB_RESOURCE_CONTEXT_DOCUMENT), "WebView2 asks for no text");
    if (SUCCEEDED(ICoreWebView2_QueryInterface(page, &IID_ICoreWebView2_4, (void **)&downloads)))
        ICoreWebView2_4_add_DownloadStarting(downloads, (ICoreWebView2DownloadStartingEventHandler *)&downloading_handler, &token);
    release(downloads);

    ICoreWebView2Controller3_put_IsVisible(controller, TRUE);
    char *script = web_script("(text) => chrome.webview.postMessage(text)");
    wchar_t *runs = wide(script);
    need(ICoreWebView2_AddScriptToExecuteOnDocumentCreated(page, runs, (ICoreWebView2AddScriptToExecuteOnDocumentCreatedCompletedHandler *)&scripted_handler), "WebView2 took no script");
    free(runs);
    free(script);
    return S_OK;
}

HANDLER(environed, IID_ICoreWebView2CreateCoreWebView2EnvironmentCompletedHandler);
static HRESULT environed(void *result, void *made) {
    if (FAILED((HRESULT)(intptr_t)result)) fail(WEB_NO_ENGINE, "WebView2 did not start", (HRESULT)(intptr_t)result);
    HRESULT newer = ICoreWebView2Environment_QueryInterface((ICoreWebView2Environment *)made, &IID_ICoreWebView2Environment10, (void **)&environment);
    if (FAILED(newer)) fail(WEB_NO_ENGINE, "WebView2 is too old", newer);
    /* In private: no cookies, no history, nothing a page stores is kept. */
    ICoreWebView2ControllerOptions *options = NULL;
    need(ICoreWebView2Environment10_CreateCoreWebView2ControllerOptions(environment, &options), "WebView2 has no options");
    ICoreWebView2ControllerOptions_put_IsInPrivateModeEnabled(options, TRUE);
    need(ICoreWebView2Environment10_CreateCoreWebView2CompositionControllerWithOptions(environment, window, options,
        (ICoreWebView2CreateCoreWebView2CompositionControllerCompletedHandler *)&controlled_handler), "WebView2 did not start");
    release(options);
    return S_OK;
}

enum { MESSAGE = WM_APP, END };

static LRESULT CALLBACK hear(HWND of, UINT message, WPARAM first, LPARAM second) {
    if (message == MESSAGE) {
        web_message((uint8_t *)second, first);
        free((void *)second);
        return 0;
    }
    if (message == END) {
        /* Closed, so the engine's processes end now rather than as they notice. */
        if (controller) ICoreWebView2Controller3_Close(controller);
        ExitProcess(0);
    }
    return DefWindowProcW(of, message, first, second);
}

_Noreturn void engine_end(void) {
    if (window) SendMessageTimeoutW(window, END, 0, 0, SMTO_NORMAL, 2000, NULL);
    ExitProcess(0);
}

void engine_message(uint8_t *message, size_t length) {
    WaitForSingleObject(started, INFINITE);
    /* A thread's queue holds 10,000 messages: a full one is waited for. */
    while (!PostMessageW(window, MESSAGE, length, (LPARAM)message)) Sleep(1);
}

void engine_prepare(void) { started = CreateEventW(NULL, TRUE, FALSE, NULL); }

_Noreturn void engine_run(void) {
    SetProcessDpiAwarenessContext(DPI_AWARENESS_CONTEXT_PER_MONITOR_AWARE_V2);
    need(CoInitializeEx(NULL, COINIT_APARTMENTTHREADED), "COM did not start");
    WNDCLASSW class = {.lpfnWndProc = hear, .hInstance = GetModuleHandleW(NULL), .lpszClassName = L"toolkit-web"};
    RegisterClassW(&class);
    window = CreateWindowExW(0, class.lpszClassName, L"", 0, 0, 0, 0, 0, HWND_MESSAGE, NULL, class.hInstance, NULL);
    if (!window) fail(WEB_NO_DISPLAY, "Windows made no window", HRESULT_FROM_WIN32(GetLastError()));

    /* The loader beside this program, and no other of its name. */
    HMODULE loader = LoadLibraryExW(L"WebView2Loader.dll", NULL, LOAD_LIBRARY_SEARCH_APPLICATION_DIR);
    HRESULT(STDAPICALLTYPE *create)(PCWSTR, PCWSTR, ICoreWebView2EnvironmentOptions *, ICoreWebView2CreateCoreWebView2EnvironmentCompletedHandler *) = NULL;
    if (loader) create = (void *)GetProcAddress(loader, "CreateCoreWebView2EnvironmentWithOptions");
    if (!create) fail(WEB_NO_ENGINE, "WebView2Loader.dll is missing", HRESULT_FROM_WIN32(GetLastError()));
    compose();
    /* The page's window is on no screen, which must not stop it drawing. */
    SetEnvironmentVariableW(L"WEBVIEW2_ADDITIONAL_BROWSER_ARGUMENTS", L"--disable-features=CalculateNativeWinOcclusion");
    wchar_t *data = wide(web_directory);
    HRESULT result = create(NULL, *data ? data : NULL, NULL, (ICoreWebView2CreateCoreWebView2EnvironmentCompletedHandler *)&environed_handler);
    free(data);
    if (FAILED(result)) fail(WEB_NO_ENGINE, "WebView2 is not installed", result);

    MSG message;
    while (GetMessageW(&message, NULL, 0, 0) > 0) {
        TranslateMessage(&message);
        DispatchMessageW(&message);
    }
    ExitProcess(0);
}

void engine_size(int w, int h, float by) {
    width = max(w, 1);
    height = max(h, 1);
    scale = by > 0 ? by : 1;
    Vector size = {(float)width, (float)height};
    need(METHOD(visual, VISUAL_PUT_SIZE, Vector)(visual, size), "the page's visual has no size");
    need(METHOD(paged, VISUAL_PUT_SIZE, Vector)(paged, size), "the page's visual has no size");
    ICoreWebView2Controller3_put_RasterizationScale(controller, scale);
    ICoreWebView2Controller3_put_Bounds(controller, ((RECT){0, 0, width, height}));
    if (!pool) capture();
    else need(METHOD(pool, POOL_RECREATE, Object *, int, int32_t, Size)(pool, graphics, BGRA8, POOL_FRAMES, (Size){width, height}), "Windows made no frame pool");
}

void engine_show(const char *at, const char *given, size_t length) {
    char *copied = malloc(length + 1);
    if (!copied) web_failed(WEB_ENDED, "out of memory");
    memcpy(copied, given, length + 1);
    free(text);
    text = copied;
    text_length = length;
    wchar_t *to = wide(at);
    opening = true;
    HRESULT result = ICoreWebView2_Navigate(page, to);
    free(to);
    need(result, "WebView2 opens no such address");
}

void engine_mouse(int what, int button, int clicks, int modifiers, int held, float x, float y) {
    (void)clicks; /* The engine counts them itself, by the person's double-click time. */
    COREWEBVIEW2_MOUSE_EVENT_KIND kind = COREWEBVIEW2_MOUSE_EVENT_KIND_MOVE;
    if (what == WEB_LEAVE) kind = COREWEBVIEW2_MOUSE_EVENT_KIND_LEAVE;
    else if (what == WEB_DOWN)
        kind = button == 1 ? COREWEBVIEW2_MOUSE_EVENT_KIND_LEFT_BUTTON_DOWN : button == 2 ? COREWEBVIEW2_MOUSE_EVENT_KIND_MIDDLE_BUTTON_DOWN : COREWEBVIEW2_MOUSE_EVENT_KIND_RIGHT_BUTTON_DOWN;
    else if (what == WEB_UP)
        kind = button == 1 ? COREWEBVIEW2_MOUSE_EVENT_KIND_LEFT_BUTTON_UP : button == 2 ? COREWEBVIEW2_MOUSE_EVENT_KIND_MIDDLE_BUTTON_UP : COREWEBVIEW2_MOUSE_EVENT_KIND_RIGHT_BUTTON_UP;
    int keys = COREWEBVIEW2_MOUSE_EVENT_VIRTUAL_KEYS_NONE;
    if (what != WEB_LEAVE) {
        if (held & 1) keys |= COREWEBVIEW2_MOUSE_EVENT_VIRTUAL_KEYS_LEFT_BUTTON;
        if (held & 2) keys |= COREWEBVIEW2_MOUSE_EVENT_VIRTUAL_KEYS_MIDDLE_BUTTON;
        if (held & 4) keys |= COREWEBVIEW2_MOUSE_EVENT_VIRTUAL_KEYS_RIGHT_BUTTON;
        if (modifiers & WEB_SHIFT) keys |= COREWEBVIEW2_MOUSE_EVENT_VIRTUAL_KEYS_SHIFT;
        if (modifiers & WEB_CTRL) keys |= COREWEBVIEW2_MOUSE_EVENT_VIRTUAL_KEYS_CONTROL;
    }
    POINT at = what == WEB_LEAVE ? (POINT){0, 0} : (POINT){(LONG)floorf(x), (LONG)floorf(y)};
    ICoreWebView2CompositionController_SendMouseInput(composition, kind, keys, 0, at);
}

/*
 * The wheel's turn that scrolls by [pixels]: the engine makes a notch (120) the person's lines of a wheel, of 100/3 of
 * the page's pixels each. What is left of a whole step is kept for the next.
 */
static int turn(float pixels, UINT asked, int page_length, double *left) {
    UINT lines = 3;
    SystemParametersInfoW(asked, 0, &lines, 0);
    double notch = lines == WHEEL_PAGESCROLL ? page_length / scale : lines * 100.0 / 3;
    if (notch <= 0) return 0;
    double steps = pixels / scale / notch * WHEEL_DELTA + *left;
    int whole = (int)steps;
    *left = steps - whole;
    return whole;
}

void engine_wheel(int modifiers, float x, float y, float across, float down) {
    static double left_across, left_down;
    int keys = (modifiers & WEB_SHIFT ? COREWEBVIEW2_MOUSE_EVENT_VIRTUAL_KEYS_SHIFT : 0) | (modifiers & WEB_CTRL ? COREWEBVIEW2_MOUSE_EVENT_VIRTUAL_KEYS_CONTROL : 0);
    POINT at = {(LONG)floorf(x), (LONG)floorf(y)};
    int vertical = -turn(down, SPI_GETWHEELSCROLLLINES, height, &left_down), horizontal = turn(across, SPI_GETWHEELSCROLLCHARS, width, &left_across);
    if (vertical) ICoreWebView2CompositionController_SendMouseInput(composition, COREWEBVIEW2_MOUSE_EVENT_KIND_WHEEL, keys, (UINT32)vertical, at);
    if (horizontal) ICoreWebView2CompositionController_SendMouseInput(composition, COREWEBVIEW2_MOUSE_EVENT_KIND_HORIZONTAL_WHEEL, keys, (UINT32)horizontal, at);
}

static void protocol(const wchar_t *method, const char *parameters) {
    wchar_t *said = wide(parameters);
    ICoreWebView2_CallDevToolsProtocolMethod(page, method, said, NULL);
    free(said);
}

/* [text] as a JSON string's inside, into [into]; what does not fit is left out. */
static const char *quoted(char *into, size_t room, const char *text) {
    size_t at = 0;
    for (const unsigned char *c = (const unsigned char *)text; *c && at + 7 < room; c++) {
        if (*c == '"' || *c == '\\') {
            into[at++] = '\\';
            into[at++] = (char)*c;
        } else if (*c < 0x20) at += (size_t)snprintf(into + at, 7, "\\u%04x", *c);
        else into[at++] = (char)*c;
    }
    into[at] = 0;
    return into;
}

void engine_key(bool down, int modifiers, bool repeated, int virtual_key, const char *code, const char *key, const char *typed) {
    char codes[64], keys[64], types[64], said[512];
    int held = (modifiers & WEB_ALT ? 1 : 0) | (modifiers & WEB_CTRL ? 2 : 0) | (modifiers & WEB_META ? 4 : 0) | (modifiers & WEB_SHIFT ? 8 : 0);
    snprintf(said, sizeof said, "{\"type\":\"%s\",\"modifiers\":%d,\"autoRepeat\":%s,\"windowsVirtualKeyCode\":%d,\"code\":\"%s\",\"key\":\"%s\",\"text\":\"%s\"}",
        !down ? "keyUp" : *typed ? "keyDown" : "rawKeyDown", held, repeated ? "true" : "false", virtual_key,
        quoted(codes, sizeof codes, code), quoted(keys, sizeof keys, key), down ? quoted(types, sizeof types, typed) : "");
    protocol(L"Input.dispatchKeyEvent", said);
}

/* The page has the keyboard as the program's view has it, though its window never does. */
void engine_focus(bool focused) {
    protocol(L"Emulation.setFocusEmulationEnabled", focused ? "{\"enabled\":true}" : "{\"enabled\":false}");
}

void engine_script(const char *script) {
    wchar_t *runs = wide(script);
    ICoreWebView2_ExecuteScript(page, runs, NULL);
    free(runs);
}
