/*
 * JNI's machine-dependent declarations for every desktop the toolkit builds its native code for, as each system's JDK
 * declares them in its own jni_md.h, so the crash handler compiles for any system on any machine against one jni.h:
 * Windows' (long is 32 bits there) and the 64-bit Unix systems' (Linux and macOS).
 */
#ifndef _JAVASOFT_JNI_MD_H_
#define _JAVASOFT_JNI_MD_H_

#if defined(_WIN32)
#define JNIEXPORT __declspec(dllexport)
#define JNIIMPORT __declspec(dllimport)
#define JNICALL __stdcall
typedef long jint;
typedef __int64 jlong;
#else
#define JNIEXPORT __attribute__((visibility("default")))
#define JNIIMPORT __attribute__((visibility("default")))
#define JNICALL
typedef int jint;
typedef long jlong;
#endif

typedef signed char jbyte;

_Static_assert(sizeof(jint) == 4 && sizeof(jlong) == 8, "jint is 32 bits and jlong 64 on every system");

#endif
