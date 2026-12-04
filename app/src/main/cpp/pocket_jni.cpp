#include <jni.h>
#include "llama.h"

#include <algorithm>
#include <memory>
#include <mutex>
#include <string>
#include <vector>

namespace {
constexpr int kBatchSize = 128;
constexpr int kContextSize = 4096;
constexpr int kReplySpaceForLongPrompts = 512;

std::string read_bytes(JNIEnv *env, jbyteArray input) {
    std::string result(env->GetArrayLength(input), '\0');
    env->GetByteArrayRegion(input, 0, static_cast<jsize>(result.size()),
                            reinterpret_cast<jbyte *>(result.data()));
    return result;
}

// A token can end partway through a Chinese character or an emoji.
size_t complete_utf8_prefix(const std::string &text) {
    size_t index = 0;
    while (index < text.size()) {
        const auto lead = static_cast<unsigned char>(text[index]);
        const size_t count = lead >= 0xf0 && lead <= 0xf4 ? 4 :
                             lead >= 0xe0 && lead <= 0xef ? 3 :
                             lead >= 0xc2 && lead <= 0xdf ? 2 : 1;
        if (index + count > text.size()) break;
        index += count;
    }
    return index;
}

bool flush_text(JNIEnv *env, jobject sink, jmethodID on_bytes, std::string &text) {
    const auto length = static_cast<jsize>(complete_utf8_prefix(text));
    if (length == 0) return true;
    jbyteArray buffer = env->NewByteArray(length);
    if (!buffer) return false;
    env->SetByteArrayRegion(buffer, 0, length, reinterpret_cast<const jbyte *>(text.data()));
    const bool keep_going = !env->ExceptionCheck() && env->CallBooleanMethod(sink, on_bytes, buffer);
    env->DeleteLocalRef(buffer);
    text.erase(0, length);
    return keep_going && !env->ExceptionCheck();
}

int generate(JNIEnv *env, llama_model *model, const std::string &prompt,
             const std::string &grammar, int max_tokens, int threads, jobject sink) {
    if (!model || prompt.empty() || max_tokens < 1 || max_tokens >= kContextSize) return -1;
    jclass sink_class = env->GetObjectClass(sink);
    const jmethodID is_active = env->GetMethodID(sink_class, "isActive", "()Z");
    const jmethodID on_bytes = env->GetMethodID(sink_class, "onBytes", "([B)Z");
    env->DeleteLocalRef(sink_class);
    if (!is_active || !on_bytes) return -1;
    const auto active = [&] { return !env->ExceptionCheck() && env->CallBooleanMethod(sink, is_active); };

    const llama_vocab *vocab = llama_model_get_vocab(model);
    const int capacity = llama_tokenize(vocab, prompt.data(), static_cast<int>(prompt.size()),
                                       nullptr, 0, true, true);
    if (capacity >= 0 || kContextSize + capacity < std::min(max_tokens, kReplySpaceForLongPrompts)) return -2;
    std::vector<llama_token> tokens(-capacity);
    const int count = llama_tokenize(vocab, prompt.data(), static_cast<int>(prompt.size()),
                                    tokens.data(), static_cast<int>(tokens.size()), true, true);
    if (count <= 0) return -1;
    const int reply_tokens = std::min(max_tokens, kContextSize - count);

    auto params = llama_context_default_params();
    params.n_ctx = kContextSize;
    params.n_batch = kBatchSize;
    params.n_ubatch = kBatchSize;
    params.n_threads = std::clamp(threads, 1, 4);
    params.n_threads_batch = params.n_threads;
    const std::unique_ptr<llama_context, decltype(&llama_free)> context(
        llama_init_from_model(model, params), llama_free);
    if (!context) return -1;

    for (int offset = 0; offset < count; offset += kBatchSize) {
        if (!active()) return 1;
        const auto batch = llama_batch_get_one(tokens.data() + offset, std::min(kBatchSize, count - offset));
        if (llama_decode(context.get(), batch) != 0) return -1;
    }

    const std::unique_ptr<llama_sampler, decltype(&llama_sampler_free)> sampler(
        llama_sampler_chain_init(llama_sampler_chain_default_params()), llama_sampler_free);
    if (!sampler) return -1;
    if (!grammar.empty()) {
        llama_sampler *constraint = llama_sampler_init_grammar(vocab, grammar.c_str(), "root");
        if (!constraint) return -1;
        llama_sampler_chain_add(sampler.get(), constraint);
        llama_sampler_chain_add(sampler.get(), llama_sampler_init_greedy());
    } else {
        llama_sampler_chain_add(sampler.get(), llama_sampler_init_top_k(20));
        llama_sampler_chain_add(sampler.get(), llama_sampler_init_top_p(0.85f, 1));
        llama_sampler_chain_add(sampler.get(), llama_sampler_init_temp(0.55f));
        llama_sampler_chain_add(sampler.get(), llama_sampler_init_dist(LLAMA_DEFAULT_SEED));
    }

    std::string pending;
    std::vector<char> piece(128);
    for (int index = 0; index < reply_tokens; ++index) {
        if (!active()) return 1;
        llama_token token = llama_sampler_sample(sampler.get(), context.get(), -1);
        if (llama_vocab_is_eog(vocab, token)) break;
        int length = llama_token_to_piece(vocab, token, piece.data(), static_cast<int>(piece.size()), 0, false);
        if (length < 0) {
            piece.resize(-length);
            length = llama_token_to_piece(vocab, token, piece.data(), static_cast<int>(piece.size()), 0, false);
        }
        if (length < 0) return -1;
        pending.append(piece.data(), length);
        if (!flush_text(env, sink, on_bytes, pending)) return 1;
        if (index + 1 < reply_tokens && llama_decode(context.get(), llama_batch_get_one(&token, 1)) != 0) return -1;
    }
    return 0;
}
}  // namespace

extern "C" JNIEXPORT jlong JNICALL
Java_com_ecosense_app_feature_advisor_NativePocket_open(JNIEnv *env, jclass, jbyteArray path) {
    try {
        static std::once_flag initialized;
        std::call_once(initialized, [] {
            llama_log_set([](ggml_log_level, const char *, void *) {}, nullptr);
            llama_backend_init();
        });
        auto params = llama_model_default_params();
        params.n_gpu_layers = 0;
        return reinterpret_cast<jlong>(llama_model_load_from_file(read_bytes(env, path).c_str(), params));
    } catch (...) {
        return 0;
    }
}

extern "C" JNIEXPORT jint JNICALL
Java_com_ecosense_app_feature_advisor_NativePocket_generate(
    JNIEnv *env, jclass, jlong handle, jbyteArray prompt, jbyteArray grammar,
    jint max_tokens, jint threads, jobject sink) {
    try {
        return generate(env, reinterpret_cast<llama_model *>(handle), read_bytes(env, prompt),
                        read_bytes(env, grammar), max_tokens, threads, sink);
    } catch (...) {
        return -1;
    }
}

extern "C" JNIEXPORT void JNICALL
Java_com_ecosense_app_feature_advisor_NativePocket_close(JNIEnv *, jclass, jlong handle) {
    if (handle) llama_model_free(reinterpret_cast<llama_model *>(handle));
}
