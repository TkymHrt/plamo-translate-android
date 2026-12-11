#include <jni.h>
#include <android/log.h>
#include "llama.h"
#include "ggml-backend.h"
#include "ggml-cpu.h"

#include <chrono>
#include <cstring>
#include <memory>
#include <mutex>
#include <stdexcept>
#include <string>
#include <vector>

namespace {
using Clock = std::chrono::steady_clock;
constexpr int kThreads = 4;
constexpr int kContext = 1536;
constexpr int kMaxPrompt = 896;
constexpr int kMaxOutput = 512;

struct Session {
    // Destroy the context (including its backend's pool reference) before the pool and model.
    std::unique_ptr<llama_model, decltype(&llama_model_free)> model{nullptr, llama_model_free};
    std::unique_ptr<ggml_threadpool, decltype(&ggml_threadpool_free)> pool{nullptr, ggml_threadpool_free};
    std::unique_ptr<llama_context, decltype(&llama_free)> ctx{nullptr, llama_free};
};

class DecodePool {
public:
    explicit DecodePool(Session &session) : session(session) {
        if (!session.pool) {
            auto params = ggml_threadpool_params_default(kThreads); // no affinity override
            params.paused = true;
            session.pool.reset(ggml_threadpool_new(&params));
            if (!session.pool) throw std::runtime_error("decode pool allocation failed");
        }
        llama_attach_threadpool(session.ctx.get(), session.pool.get(), nullptr);
    }
    ~DecodePool() {
        // Graph calls synchronize before we can pause or detach, including cancellation paths.
        ggml_threadpool_pause(session.pool.get());
        llama_detach_threadpool(session.ctx.get());
    }
    DecodePool(const DecodePool &) = delete;
    DecodePool &operator=(const DecodePool &) = delete;
private:
    Session &session;
};

void fail(JNIEnv *env, const std::exception &e) {
    if (!env->ExceptionCheck()) env->ThrowNew(env->FindClass("java/lang/IllegalStateException"), e.what());
}

std::string bytes(JNIEnv *env, jbyteArray value) {
    std::string out(env->GetArrayLength(value), '\0');
    env->GetByteArrayRegion(value, 0, out.size(), reinterpret_cast<jbyte *>(out.data()));
    if (env->ExceptionCheck()) throw std::runtime_error("reading input failed");
    return out;
}

void append(const llama_vocab *vocab, std::vector<llama_token> &dst, const std::string &text,
            bool add_special, bool parse_special) {
    std::vector<llama_token> tokens(text.size() + 8);
    int n = llama_tokenize(vocab, text.data(), text.size(), tokens.data(), tokens.size(), add_special, parse_special);
    if (n < 0) {
        tokens.resize(-n);
        n = llama_tokenize(vocab, text.data(), text.size(), tokens.data(), tokens.size(), add_special, parse_special);
    }
    if (n < 0) throw std::runtime_error("tokenization failed");
    dst.insert(dst.end(), tokens.begin(), tokens.begin() + n);
}

void logger(enum ggml_log_level level, const char *text, void *) {
    if (level == GGML_LOG_LEVEL_ERROR || level == GGML_LOG_LEVEL_WARN) {
        __android_log_write(level == GGML_LOG_LEVEL_ERROR ? ANDROID_LOG_ERROR : ANDROID_LOG_WARN, "RodinMT", text);
    }
}

void decode(llama_context *ctx, llama_token *tokens, int32_t count) {
    llama_batch batch{};
    batch.n_tokens = count;
    batch.token = tokens;
    int status = llama_decode(ctx, batch);
    llama_synchronize(ctx);
    if (status != 0) throw std::runtime_error("llama_decode failed");
}

jbyteArray make_bytes(JNIEnv *env, const std::string &text) {
    auto result = env->NewByteArray(text.size());
    if (!result) throw std::runtime_error("result allocation failed");
    env->SetByteArrayRegion(result, 0, text.size(), reinterpret_cast<const jbyte *>(text.data()));
    return result;
}
}

extern "C" JNIEXPORT jlong JNICALL Java_dev_rodin_mt_Native_open(JNIEnv *env, jclass, jbyteArray path) {
    try {
        static std::once_flag once;
        std::call_once(once, [] { llama_log_set(logger, nullptr); llama_backend_init(); });
        auto session = std::make_unique<Session>();
        auto model_params = llama_model_default_params();
        model_params.load_mode = LLAMA_LOAD_MODE_NONE; // explicit reads, not mmap
        ggml_backend_dev_t devices[]{nullptr}; // empty list: CPU only
        model_params.devices = devices;
        model_params.n_gpu_layers = 0;
        const auto filename = bytes(env, path);
        session->model.reset(llama_model_load_from_file(filename.c_str(), model_params));
        if (!session->model) throw std::runtime_error("model load failed");
        auto params = llama_context_default_params();
        params.n_ctx = kContext;
        params.n_batch = kMaxPrompt;
        params.n_ubatch = 256;
        params.n_threads = kThreads;
        params.n_threads_batch = kThreads;
        params.no_perf = true;
        session->ctx.reset(llama_init_from_model(session->model.get(), params));
        if (!session->ctx) throw std::runtime_error("context initialization failed");
        return reinterpret_cast<jlong>(session.release());
    } catch (const std::exception &e) { fail(env, e); return 0; }
}

extern "C" JNIEXPORT void JNICALL Java_dev_rodin_mt_Native_close(JNIEnv *, jclass, jlong handle) {
    delete reinterpret_cast<Session *>(handle);
}

extern "C" JNIEXPORT jbyteArray JNICALL Java_dev_rodin_mt_Native_translate(JNIEnv *env, jclass,
        jlong handle, jboolean to_japanese, jbyteArray source, jobject cancelled, jbooleanArray truncated, jobject progress) {
    try {
        auto &session = *reinterpret_cast<Session *>(handle);
        auto *ctx = session.ctx.get();
        auto *vocab = llama_model_get_vocab(session.model.get());
        const auto cancel_class = env->GetObjectClass(cancelled);
        const auto get_cancelled = env->GetMethodID(cancel_class, "get", "()Z");
        env->DeleteLocalRef(cancel_class);
        if (!get_cancelled) throw std::runtime_error("cancellation callback unavailable");
        jmethodID on_prefix = nullptr;
        if (progress) {
            auto cls = env->GetObjectClass(progress);
            on_prefix = env->GetMethodID(cls, "accept", "([B)V");
            env->DeleteLocalRef(cls);
            if (!on_prefix) throw std::runtime_error("progress callback unavailable");
        }
        auto check_cancel = [&] {
            if (env->CallBooleanMethod(cancelled, get_cancelled) || env->ExceptionCheck()) throw std::runtime_error("cancelled");
        };
        std::vector<llama_token> prompt;
        append(vocab, prompt, "<|plamo:tag|>dataset<|plamo:msg|>translation<|plamo:tag|>input<|plamo:msg|>", true, true);
        append(vocab, prompt, bytes(env, source), false, false);
        append(vocab, prompt, std::string("<|plamo:tag|>output<|plamo:key|>lang<|plamo:val|>") +
               (to_japanese ? "ja" : "en") + "<|plamo:msg|>", false, true);
        if (prompt.size() > kMaxPrompt) throw std::runtime_error("input exceeds token limit (please split)");
        auto sampler = std::unique_ptr<llama_sampler, decltype(&llama_sampler_free)>(llama_sampler_init_greedy(), llama_sampler_free);
        check_cancel();
        llama_memory_clear(llama_get_memory(ctx), false);
        decode(ctx, prompt.data(), prompt.size());
        check_cancel();

        std::string output;
        jboolean reached_limit = JNI_TRUE;
        {
            DecodePool generation(session); // only generation borrows the resident workers
            Clock::time_point next_prefix{};
            for (int generated = 0; generated < kMaxOutput; ++generated) {
                check_cancel();
                auto token = llama_sampler_sample(sampler.get(), ctx, -1);
                const char *name = llama_vocab_get_text(vocab, token);
                if (llama_vocab_is_eog(vocab, token) || token == llama_vocab_bos(vocab) ||
                    (name && std::strcmp(name, "<|plamo:tag|>") == 0)) {
                    reached_limit = JNI_FALSE;
                    break;
                }
                char piece[256];
                auto n = llama_token_to_piece(vocab, token, piece, sizeof(piece), 0, false);
                if (n < 0) {
                    std::string buffer(-n, '\0');
                    n = llama_token_to_piece(vocab, token, buffer.data(), buffer.size(), 0, false);
                    if (n < 0) throw std::runtime_error("invalid generated token");
                    output.append(buffer.data(), n);
                } else {
                    output.append(piece, n);
                }
                if (progress && !output.empty() && Clock::now() >= next_prefix) {
                    check_cancel();
                    next_prefix = Clock::now() + std::chrono::milliseconds(85);
                    // Java decodes only complete UTF-8 code points; tokens can split a character.
                    auto prefix = make_bytes(env, output);
                    if (!env->ExceptionCheck()) env->CallVoidMethod(progress, on_prefix, prefix);
                    env->DeleteLocalRef(prefix);
                    if (env->ExceptionCheck()) throw std::runtime_error("progress callback failed");
                }
                if (generated + 1 < kMaxOutput) decode(ctx, &token, 1);
            }
        }
        check_cancel();
        env->SetBooleanArrayRegion(truncated, 0, 1, &reached_limit);
        if (env->ExceptionCheck()) return nullptr;
        return make_bytes(env, output);
    } catch (const std::exception &e) { fail(env, e); return nullptr; }
}
