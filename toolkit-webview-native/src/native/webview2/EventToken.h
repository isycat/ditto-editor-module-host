/* The one type WebView2.h takes from the Windows SDK's EventToken.h, which the pinned Zig's headers have under another case. */
#ifndef TOOLKIT_EVENT_TOKEN_H
#define TOOLKIT_EVENT_TOKEN_H

typedef struct EventRegistrationToken {
    __int64 value;
} EventRegistrationToken;

#endif
