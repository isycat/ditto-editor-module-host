/*
 * macOS Quick Look Thumbnail Extension (QLThumbnailProvider) for ditto apps.
 *
 * Bundled inside `<App>.app/Contents/PlugIns/<App>Thumbnailer.appex`.
 * Resolves thumbnails in three tiers matching the Windows and Linux providers:
 *   1a. Embedded uncompressed `thumbnail.png` / `Metadata/thumbnail.png` inside ZIP archives.
 *   1b. Per-user disk cache at `~/Library/Caches/ditto/thumbnails/<sha256(path\nsize\nmtime)>.png`.
 *   2.  Enclosing app launcher (`<App>.app/Contents/MacOS/<App> --thumbnail <in> <out.png> <size>`).
 */

#import <Foundation/Foundation.h>
#import <QuickLookThumbnailing/QuickLookThumbnailing.h>
#import <ImageIO/ImageIO.h>
#import <CommonCrypto/CommonDigest.h>
#import <sys/stat.h>

static uint16_t ditto_rd16(const uint8_t *p) {
    return (uint16_t)p[0] | ((uint16_t)p[1] << 8);
}

static uint32_t ditto_rd32(const uint8_t *p) {
    return (uint32_t)p[0] | ((uint32_t)p[1] << 8) | ((uint32_t)p[2] << 16) | ((uint32_t)p[3] << 24);
}

static NSData *dittoExtractZipStoredThumbnail(NSURL *fileURL) {
    NSData *data = [NSData dataWithContentsOfURL:fileURL options:NSDataReadingMappedIfSafe error:nil];
    if (!data || data.length < 22) return nil;
    const uint8_t *b = (const uint8_t *)data.bytes;
    if (b[0] != 'P' || b[1] != 'K') return nil;

    NSInteger minPos = (NSInteger)data.length - 65558;
    if (minPos < 0) minPos = 0;
    NSInteger eocd = -1;
    for (NSInteger i = (NSInteger)data.length - 22; i >= minPos; i--) {
        if (ditto_rd32(b + i) == 0x06054b50U) { eocd = i; break; }
    }
    if (eocd < 0) return nil;

    uint32_t cdSize = ditto_rd32(b + eocd + 12);
    uint32_t cdOff = ditto_rd32(b + eocd + 16);
    if ((uint64_t)cdOff + cdSize > data.length) return nil;

    uint32_t pos = cdOff;
    uint32_t cdEnd = cdOff + cdSize;
    while (pos + 46 <= cdEnd) {
        if (ditto_rd32(b + pos) != 0x02014b50U) break;
        uint16_t method = ditto_rd16(b + pos + 10);
        uint32_t compSize = ditto_rd32(b + pos + 20);
        uint16_t nameLen = ditto_rd16(b + pos + 28);
        uint16_t extraLen = ditto_rd16(b + pos + 30);
        uint16_t commentLen = ditto_rd16(b + pos + 32);
        uint32_t localOff = ditto_rd32(b + pos + 42);
        if (pos + 46 + nameLen > cdEnd) break;
        NSString *name = [[NSString alloc] initWithBytes:(b + pos + 46) length:nameLen encoding:NSUTF8StringEncoding];
        if (method == 0 && compSize > 8 && name &&
            ([name caseInsensitiveCompare:@"thumbnail.png"] == NSOrderedSame ||
             [name caseInsensitiveCompare:@"Metadata/thumbnail.png"] == NSOrderedSame ||
             [name caseInsensitiveCompare:@"Thumbnails/thumbnail.png"] == NSOrderedSame)) {
            if ((uint64_t)localOff + 30 > data.length) return nil;
            if (ditto_rd32(b + localOff) != 0x04034b50U) return nil;
            uint64_t dataOff = (uint64_t)localOff + 30 + ditto_rd16(b + localOff + 26) + ditto_rd16(b + localOff + 28);
            if (dataOff + compSize <= data.length) {
                return [NSData dataWithBytes:(b + dataOff) length:compSize];
            }
        }
        pos += 46U + nameLen + extraLen + commentLen;
    }
    return nil;
}

static NSString *dittoCachePathForURL(NSURL *fileURL) {
    NSString *resolved = fileURL.URLByResolvingSymlinksInPath.path ?: fileURL.path;
    struct stat st;
    if (stat(resolved.fileSystemRepresentation, &st) != 0) return nil;

    NSString *payload = [NSString stringWithFormat:@"%@\n%lld\n%ld", resolved, (long long)st.st_size, (long)st.st_mtimespec.tv_sec];
    NSData *utf8 = [payload dataUsingEncoding:NSUTF8StringEncoding];
    unsigned char digest[CC_SHA256_DIGEST_LENGTH];
    CC_SHA256(utf8.bytes, (CC_LONG)utf8.length, digest);
    NSMutableString *hex = [NSMutableString stringWithCapacity:CC_SHA256_DIGEST_LENGTH * 2];
    for (int i = 0; i < CC_SHA256_DIGEST_LENGTH; i++) {
        [hex appendFormat:@"%02x", digest[i]];
    }
    NSString *cacheDir = [NSHomeDirectory() stringByAppendingPathComponent:@"Library/Caches/ditto/thumbnails"];
    return [cacheDir stringByAppendingPathComponent:[hex stringByAppendingString:@".png"]];
}

static BOOL dittoRenderViaEnclosingApp(NSURL *fileURL, NSString *cachePath, NSInteger sizePx) {
    /* Appex lives at <App>.app/Contents/PlugIns/<Name>.appex */
    NSURL *appURL = NSBundle.mainBundle.bundleURL.URLByDeletingLastPathComponent.URLByDeletingLastPathComponent.URLByDeletingLastPathComponent;
    NSBundle *appBundle = [NSBundle bundleWithURL:appURL];
    NSURL *exeURL = appBundle.executableURL;
    if (!exeURL) return NO;

    NSString *cacheDir = cachePath.stringByDeletingLastPathComponent;
    [NSFileManager.defaultManager createDirectoryAtPath:cacheDir withIntermediateDirectories:YES attributes:nil error:nil];
    NSString *tmpPath = [NSString stringWithFormat:@"%@.%d.tmp.png", cachePath, getpid()];

    NSTask *task = [[NSTask alloc] init];
    task.executableURL = exeURL;
    task.arguments = @[ @"--thumbnail", fileURL.path, tmpPath, [NSString stringWithFormat:@"%ld", (long)sizePx] ];
    NSError *err = nil;
    if (![task launchAndReturnError:&err]) return NO;

    dispatch_semaphore_t done = dispatch_semaphore_create(0);
    task.terminationHandler = ^(NSTask *t) { (void)t; dispatch_semaphore_signal(done); };
    if (dispatch_semaphore_wait(done, dispatch_time(DISPATCH_TIME_NOW, (int64_t)(12 * NSEC_PER_SEC))) != 0) {
        [task terminate];
        [NSFileManager.defaultManager removeItemAtPath:tmpPath error:nil];
        return NO;
    }
    if (task.terminationStatus != 0 || ![NSFileManager.defaultManager fileExistsAtPath:tmpPath]) {
        [NSFileManager.defaultManager removeItemAtPath:tmpPath error:nil];
        return NO;
    }
    [NSFileManager.defaultManager removeItemAtPath:cachePath error:nil];
    return [NSFileManager.defaultManager moveItemAtPath:tmpPath toPath:cachePath error:nil];
}

static QLThumbnailReply *dittoReplyFromImageSource(CGImageSourceRef src, CGSize maxSize) {
    if (!src) return nil;
    CGImageRef img = CGImageSourceCreateImageAtIndex(src, 0, NULL);
    if (!img) return nil;

    CGFloat srcW = (CGFloat)CGImageGetWidth(img);
    CGFloat srcH = (CGFloat)CGImageGetHeight(img);
    if (srcW <= 0 || srcH <= 0) { CGImageRelease(img); return nil; }
    CGFloat scale = MIN(maxSize.width / srcW, maxSize.height / srcH);
    if (scale > 1.0) scale = 1.0;
    CGSize ctxSize = CGSizeMake(MAX(1.0, floor(srcW * scale)), MAX(1.0, floor(srcH * scale)));

    QLThumbnailReply *reply = [QLThumbnailReply replyWithContextSize:ctxSize drawingBlock:^BOOL(CGContextRef ctx) {
        CGContextDrawImage(ctx, CGRectMake(0, 0, ctxSize.width, ctxSize.height), img);
        CGImageRelease(img);
        return YES;
    }];
    return reply;
}

@interface DittoThumbnailProvider : QLThumbnailProvider
@end

@implementation DittoThumbnailProvider

- (void)provideThumbnailForFileRequest:(QLFileThumbnailRequest *)request
                     completionHandler:(void (^)(QLThumbnailReply * _Nullable, NSError * _Nullable))handler {
    NSURL *url = request.fileURL;
    CGSize maxPx = CGSizeMake(request.maximumSize.width * request.scale, request.maximumSize.height * request.scale);

    NSData *zipPng = dittoExtractZipStoredThumbnail(url);
    if (zipPng) {
        CGImageSourceRef src = CGImageSourceCreateWithData((__bridge CFDataRef)zipPng, NULL);
        QLThumbnailReply *reply = dittoReplyFromImageSource(src, maxPx);
        if (src) CFRelease(src);
        if (reply) { handler(reply, nil); return; }
    }

    NSString *cachePath = dittoCachePathForURL(url);
    if (!cachePath) { handler(nil, nil); return; }

    if (![NSFileManager.defaultManager fileExistsAtPath:cachePath]) {
        NSInteger reqSize = (NSInteger)MAX(256.0, MIN(512.0, MAX(maxPx.width, maxPx.height)));
        dittoRenderViaEnclosingApp(url, cachePath, reqSize);
    }

    if ([NSFileManager.defaultManager fileExistsAtPath:cachePath]) {
        CGImageSourceRef src = CGImageSourceCreateWithURL((__bridge CFURLRef)[NSURL fileURLWithPath:cachePath], NULL);
        QLThumbnailReply *reply = dittoReplyFromImageSource(src, maxPx);
        if (src) CFRelease(src);
        if (reply) { handler(reply, nil); return; }
    }

    handler(nil, nil);
}

@end
