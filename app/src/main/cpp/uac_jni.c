/* uac.c for Kotlin (UsbReamp.kt). The callbacks come on the calling thread. */
#include "uac.h"

#include <errno.h>
#include <jni.h>
#include <stdlib.h>

typedef struct { JNIEnv *env; jobject sink; jmethodID stopped, heard; jfloatArray five, six; } Sink;

static int stopped(void *ctx) {
    Sink *s = ctx;
    jboolean r = (*s->env)->CallBooleanMethod(s->env, s->sink, s->stopped);
    return (*s->env)->ExceptionCheck(s->env) || r;
}

static int heard(void *ctx, const float *five, const float *six) {
    Sink *s = ctx;
    if ((*s->env)->ExceptionCheck(s->env)) return UAC_CLIENT_FAILED;
    (*s->env)->SetFloatArrayRegion(s->env, s->five, 0, UAC_CHUNK, five);
    (*s->env)->SetFloatArrayRegion(s->env, s->six, 0, UAC_CHUNK, six);
    jboolean more = (*s->env)->CallBooleanMethod(s->env, s->sink, s->heard, s->five, s->six);
    if ((*s->env)->ExceptionCheck(s->env)) return UAC_CLIENT_FAILED;
    return more ? 1 : 0;
}

JNIEXPORT jint JNICALL Java_br_app_hxpad_Uac_stream(JNIEnv *env, jobject self, jint fd, jfloatArray jdry, jfloatArray jleft, jfloatArray jright, jobject sink, jintArray jstats) {
    (void)self;
    int nd = (*env)->GetArrayLength(env, jdry), wanted = jleft ? (*env)->GetArrayLength(env, jleft) : 0, err = -ENOMEM;
    float *dry = malloc(sizeof(float) * (nd + 1)), *left = NULL, *right = NULL;
    uac_stats st = { 0 };
    Sink s = { env, sink, NULL, NULL, NULL, NULL };
    jclass type = (*env)->GetObjectClass(env, sink);
    s.stopped = (*env)->GetMethodID(env, type, "stopped", "()Z");
    if (s.stopped) s.heard = (*env)->GetMethodID(env, type, "heard", "([F[F)Z");
    if (s.heard) s.five = (*env)->NewFloatArray(env, UAC_CHUNK);
    if (s.five) s.six = (*env)->NewFloatArray(env, UAC_CHUNK);
    if (wanted) { left = calloc(wanted, sizeof(float)); right = calloc(wanted, sizeof(float)); }
    if (dry && s.six && (!wanted || (left && right))) {
        (*env)->GetFloatArrayRegion(env, jdry, 0, nd, dry);
        uac_client client = { &s, stopped, heard };
        err = uac_stream(fd, dry, nd, left, right, wanted, &client, &st);
        /* with an exception of the callback's on its way nothing more is asked of Java */
        if (!(*env)->ExceptionCheck(env)) {
            if (wanted) {
                (*env)->SetFloatArrayRegion(env, jleft, 0, wanted, left);
                (*env)->SetFloatArrayRegion(env, jright, 0, wanted, right);
            }
            jint told[9] = { st.packets_in, st.bad_in, st.empty_in, st.frames_in, st.frames_out, st.bad_out, st.gaps_in, st.gaps_out, st.lost };
            (*env)->SetIntArrayRegion(env, jstats, 0, 9, told);
        }
    }
    free(dry);
    free(left);
    free(right);
    return err;
}

JNIEXPORT jint JNICALL Java_br_app_hxpad_Uac_reattach(JNIEnv *env, jobject self, jint fd, jint interface) {
    (void)env; (void)self;
    return uac_reattach(fd, interface);
}
