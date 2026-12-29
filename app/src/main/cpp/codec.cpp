#include <jni.h>
#include <opus.h>
#include <vector>
#include <memory>
#include <algorithm>

namespace {
constexpr int frame = 320, limit = 480000;
using Bytes = std::vector<unsigned char>;
void put(Bytes& b, int n) {
    b.push_back(n >> 8);
    b.push_back(n & 255);
}
int get(const Bytes& b, size_t pos) { return b[pos] * 256 + b[pos+1]; }
}

extern "C" JNIEXPORT jbyteArray JNICALL
Java_dev_purv_recording_OpusEncoder_pack(JNIEnv* env, jobject, jshortArray pcm, jint n) {
    if (n <= 0 || n > limit || n > env->GetArrayLength(pcm)) return nullptr;
    int error, delay;
    std::unique_ptr<OpusEncoder, decltype(&opus_encoder_destroy)> enc(
        opus_encoder_create(16000, 1, OPUS_APPLICATION_VOIP, &error), opus_encoder_destroy);
    if (!enc || opus_encoder_ctl(enc.get(), OPUS_SET_BITRATE(24000)) ||
        opus_encoder_ctl(enc.get(), OPUS_SET_COMPLEXITY(4)) ||
        opus_encoder_ctl(enc.get(), OPUS_GET_LOOKAHEAD(&delay))) return nullptr;
    const int padded = ((n + delay + frame - 1) / frame) * frame;
    std::vector<jshort> data(padded);
    env->GetShortArrayRegion(pcm, 0, n, data.data());
    Bytes bytes;
    bytes.reserve(n/4 + 1024);
    put(bytes, delay);
    unsigned char packet[1275];
    for (int i=0; i<padded; i+=frame) {
        int size = opus_encode(enc.get(), &data[i], frame, packet, sizeof(packet));
        if (size <= 0) return nullptr;
        put(bytes, size);
        bytes.insert(bytes.end(), packet, packet+size);
    }
    auto result = env->NewByteArray(bytes.size());
    if (result) env->SetByteArrayRegion(result, 0, bytes.size(), reinterpret_cast<jbyte*>(bytes.data()));
    return result;
}

extern "C" JNIEXPORT jshortArray JNICALL
Java_dev_purv_recording_OpusEncoder_unpack(JNIEnv* env, jobject, jbyteArray raw, jint n) {
    int size = env->GetArrayLength(raw);
    if (n <= 0 || n > limit || size < 5 || size > 2000000) return nullptr;
    Bytes b(size);
    env->GetByteArrayRegion(raw, 0, size, reinterpret_cast<jbyte*>(b.data()));
    int error, delay = get(b, 0);
    if (delay > frame) return nullptr;
    std::unique_ptr<OpusDecoder, decltype(&opus_decoder_destroy)> dec(
        opus_decoder_create(16000, 1, &error), opus_decoder_destroy);
    if (!dec) return nullptr;
    std::vector<jshort> data(((n+delay+frame-1)/frame)*frame);
    size_t pos=2;
    for (size_t i=0; i<data.size(); i+=frame) {
        if (pos+2 > b.size()) return nullptr;
        int len=get(b,pos);
        pos+=2;
        if (!len || len>1275 || pos+len>b.size() ||
            opus_decode(dec.get(), &b[pos], len, &data[i], frame, 0) != frame) return nullptr;
        pos+=len;
    }
    if (pos != b.size()) return nullptr;
    auto result=env->NewShortArray(n);
    if (result) env->SetShortArrayRegion(result, 0, n, &data[delay]);
    return result;
}
