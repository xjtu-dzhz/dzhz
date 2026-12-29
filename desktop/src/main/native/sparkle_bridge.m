// Sparkle JNI 桥（macOS）：把 Kotlin 调用切到 AppKit 主线程交给 SPUStandardUpdaterController。
// 非沙盒 ad-hoc 包不走 XPCServices，框架与辅助程序在打包阶段统一做 ad-hoc 重签。
#import <AppKit/AppKit.h>
#import <Foundation/Foundation.h>
#import <Sparkle/Sparkle.h>
#include <jni.h>
#include <pthread.h>

typedef void (^DZBlock)(void);

static SPUStandardUpdaterController *gController = nil;

static void runOnMainSync(DZBlock block) {
    if (pthread_main_np()) {
        block();
    } else {
        dispatch_sync(dispatch_get_main_queue(), block);
    }
}

static void runOnMainAsync(DZBlock block) {
    if (pthread_main_np()) {
        block();
    } else {
        dispatch_async(dispatch_get_main_queue(), block);
    }
}

static SPUUpdater *ensureStartedUpdater(void) {
    if (gController == nil) {
        gController = [[SPUStandardUpdaterController alloc] initWithStartingUpdater:NO
                                                                   updaterDelegate:nil
                                                                userDriverDelegate:nil];
        NSError *error = nil;
        if (![gController.updater startUpdater:&error]) {
            NSLog(@"[SparkleBridge] startUpdater failed: %@", error);
        }
    }
    return gController.updater;
}

JNIEXPORT jboolean JNICALL
Java_com_xjtu_toolbox_desktop_SparkleBridge_nativeAvailable(JNIEnv *env, jobject self) {
    (void)env; (void)self;
    NSString *feed = [[NSBundle mainBundle] objectForInfoDictionaryKey:@"SUFeedURL"];
    NSString *pubKey = [[NSBundle mainBundle] objectForInfoDictionaryKey:@"SUPublicEDKey"];
    return (NSClassFromString(@"SPUStandardUpdaterController") != Nil && feed.length > 0 && pubKey.length > 0)
        ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT void JNICALL
Java_com_xjtu_toolbox_desktop_SparkleBridge_nativeStart(JNIEnv *env, jobject self) {
    (void)env; (void)self;
    runOnMainAsync(^{
        ensureStartedUpdater();
    });
}

JNIEXPORT void JNICALL
Java_com_xjtu_toolbox_desktop_SparkleBridge_nativeCheckForUpdates(JNIEnv *env, jobject self) {
    (void)env; (void)self;
    runOnMainAsync(^{
        [ensureStartedUpdater() checkForUpdates];
    });
}

JNIEXPORT jboolean JNICALL
Java_com_xjtu_toolbox_desktop_SparkleBridge_nativeGetAutomaticallyChecks(JNIEnv *env, jobject self) {
    (void)env; (void)self;
    __block BOOL value = NO;
    runOnMainSync(^{
        value = ensureStartedUpdater().automaticallyChecksForUpdates;
    });
    return value ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT void JNICALL
Java_com_xjtu_toolbox_desktop_SparkleBridge_nativeSetAutomaticallyChecks(JNIEnv *env, jobject self, jboolean enabled) {
    (void)env; (void)self;
    BOOL flag = (enabled == JNI_TRUE);
    runOnMainAsync(^{
        ensureStartedUpdater().automaticallyChecksForUpdates = flag;
    });
}
