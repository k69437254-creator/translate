#include <jni.h>
#include <android/log.h>
#include <llama.h>

#include <algorithm>
#include <atomic>
#include <cstdint>
#include <exception>
#include <new>
#include <mutex>
#include <string>
#include <vector>

#define LOG_TAG "PSLinkNative"
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)

static std::mutex g_mutex;
static llama_model *g_model = nullptr;
static llama_context *g_context = nullptr;
static std::atomic<uint64_t> g_cancel_generation{0};
static std::once_flag g_backend_once;

static jstring to_java(JNIEnv *env, const std::string &value) {
    std::vector<jchar> utf16;
    for (size_t i = 0; i < value.size();) {
        const unsigned char first = static_cast<unsigned char>(value[i++]);
        uint32_t codepoint = first;
        int continuation = 0;
        if ((first & 0xE0) == 0xC0) { codepoint = first & 0x1F; continuation = 1; }
        else if ((first & 0xF0) == 0xE0) { codepoint = first & 0x0F; continuation = 2; }
        else if ((first & 0xF8) == 0xF0) { codepoint = first & 0x07; continuation = 3; }
        for (int j = 0; j < continuation && i < value.size(); ++j) {
            codepoint = (codepoint << 6) | (static_cast<unsigned char>(value[i++]) & 0x3F);
        }
        if (codepoint <= 0xFFFF) utf16.push_back(static_cast<jchar>(codepoint));
        else {
            codepoint -= 0x10000;
            utf16.push_back(static_cast<jchar>(0xD800 + (codepoint >> 10)));
            utf16.push_back(static_cast<jchar>(0xDC00 + (codepoint & 0x3FF)));
        }
    }
    return env->NewString(utf16.data(), static_cast<jsize>(utf16.size()));
}

static jstring to_error(JNIEnv *env, const std::string &message) {
    return to_java(env, "[[PSLINK_ERROR]]" + message);
}

static std::string from_java(JNIEnv *env, jstring value) {
    const jchar *chars = env->GetStringChars(value, nullptr);
    if (!chars) return {};
    const jsize length = env->GetStringLength(value);
    std::string utf8;
    utf8.reserve(static_cast<size_t>(length) * 3);
    for (jsize i = 0; i < length; ++i) {
        uint32_t cp = chars[i];
        if (cp >= 0xD800 && cp <= 0xDBFF && i + 1 < length) {
            const uint32_t low = chars[i + 1];
            if (low >= 0xDC00 && low <= 0xDFFF) {
                cp = 0x10000 + ((cp - 0xD800) << 10) + (low - 0xDC00);
                ++i;
            }
        }
        if (cp <= 0x7F) utf8.push_back(static_cast<char>(cp));
        else if (cp <= 0x7FF) {
            utf8.push_back(static_cast<char>(0xC0 | (cp >> 6)));
            utf8.push_back(static_cast<char>(0x80 | (cp & 0x3F)));
        } else if (cp <= 0xFFFF) {
            utf8.push_back(static_cast<char>(0xE0 | (cp >> 12)));
            utf8.push_back(static_cast<char>(0x80 | ((cp >> 6) & 0x3F)));
            utf8.push_back(static_cast<char>(0x80 | (cp & 0x3F)));
        } else {
            utf8.push_back(static_cast<char>(0xF0 | (cp >> 18)));
            utf8.push_back(static_cast<char>(0x80 | ((cp >> 12) & 0x3F)));
            utf8.push_back(static_cast<char>(0x80 | ((cp >> 6) & 0x3F)));
            utf8.push_back(static_cast<char>(0x80 | (cp & 0x3F)));
        }
    }
    env->ReleaseStringChars(value, chars);
    return utf8;
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_aram_pslink_NativeLlama_loadModelNative(JNIEnv *env, jobject, jstring j_path, jint context_size, jint thread_count, jint gpu_layers) {
    std::lock_guard<std::mutex> lock(g_mutex);
    const std::string path_value = from_java(env, j_path);
    if (path_value.empty()) return to_error(env, "تعذّر قراءة مسار ملف النموذج.");

    if (g_context) { llama_free(g_context); g_context = nullptr; }
    if (g_model) { llama_model_free(g_model); g_model = nullptr; }
    std::call_once(g_backend_once, [] { llama_backend_init(); });

    llama_model_params model_params = llama_model_default_params();
#if defined(PSLINK_USE_VULKAN)
    model_params.n_gpu_layers = std::clamp<int>(gpu_layers, 0, 8);
#else
    model_params.n_gpu_layers = 0;
#endif
    // The pinned llama.cpp revision manages GGUF mapping internally.
    try {
        g_model = llama_model_load_from_file(path_value.c_str(), model_params);
    } catch (const std::exception &error) {
        LOGE("model load exception: %s", error.what());
        return to_error(env, "استثناء أثناء تحميل النموذج: " + std::string(error.what()));
    } catch (...) {
        return to_error(env, "حدث خطأ أصلي غير معروف أثناء تحميل النموذج.");
    }
    if (!g_model) {
        return to_error(env, "تعذّر تحميل النموذج. تحقق من اكتمال التنزيل وتوفر الذاكرة.");
    }

    llama_context_params context_params = llama_context_default_params();
    const uint32_t trained = llama_model_n_ctx_train(g_model);
    const uint32_t context_limit = std::max<uint32_t>(1024, std::min<uint32_t>(4096, trained == 0 ? 2048 : trained));
    context_params.n_ctx = std::clamp<uint32_t>(static_cast<uint32_t>(std::max<jint>(context_size, 1024)), 1024, context_limit);
    context_params.n_batch = 256;
    context_params.n_ubatch = 256;
    context_params.n_threads = std::clamp<int>(thread_count, 2, 8);
    context_params.n_threads_batch = context_params.n_threads;
    try {
        g_context = llama_init_from_model(g_model, context_params);
    } catch (const std::exception &error) {
        LOGE("context init exception: %s", error.what());
        llama_model_free(g_model);
        g_model = nullptr;
        return to_error(env, "تعذّر إنشاء سياق النموذج: " + std::string(error.what()));
    } catch (...) {
        llama_model_free(g_model);
        g_model = nullptr;
        return to_error(env, "حدث خطأ أصلي غير معروف أثناء إنشاء سياق النموذج.");
    }
    if (!g_context) {
        llama_model_free(g_model);
        g_model = nullptr;
        return to_error(env, "لم تكفِ ذاكرة الجهاز لإنشاء سياق النموذج.");
    }
    return nullptr;
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_aram_pslink_NativeLlama_translateNative(JNIEnv *env, jobject, jstring j_prompt, jint max_tokens, jlong expected_cancel_generation) {
    try {
        return [&]() -> jstring {
            std::lock_guard<std::mutex> lock(g_mutex);
    const uint64_t cancel_generation = static_cast<uint64_t>(expected_cancel_generation);
    if (g_cancel_generation.load(std::memory_order_acquire) != cancel_generation) {
        return to_error(env, "أُلغيت عملية الترجمة قبل بدء الاستدلال.");
    }
    if (!g_model || !g_context) return to_error(env, "حمّل نموذج الترجمة أولًا.");

    const std::string prompt = from_java(env, j_prompt);
    if (prompt.empty()) return to_error(env, "تعذّر قراءة نص الترجمة.");

    const llama_vocab *vocab = llama_model_get_vocab(g_model);
    std::string inference_prompt = prompt;
    bool prompt_formatted = false;
    const char *chat_template = llama_model_chat_template(g_model, nullptr);
    if (chat_template != nullptr) {
        const char *system_prompt =
            "You are not a chatbot and you are not a general assistant. "
            "You are a strict English-to-Arabic translation engine. "
            "Translate only the text supplied by the user. "
            "Never greet the user, answer questions, add explanations, or offer help. "
            "Return only the Arabic translation.";
        const llama_chat_message messages[2] = {
            {"system", system_prompt},
            {"user", prompt.c_str()},
        };
        std::vector<char> formatted(std::max<size_t>(prompt.size() * 4 + 1024, 4096));
        int32_t formatted_size = llama_chat_apply_template(chat_template, messages, 2, true,
                                                           formatted.data(), static_cast<int32_t>(formatted.size()));
        if (formatted_size > static_cast<int32_t>(formatted.size())) {
            formatted.resize(static_cast<size_t>(formatted_size) + 1);
            formatted_size = llama_chat_apply_template(chat_template, messages, 2, true,
                                                       formatted.data(), static_cast<int32_t>(formatted.size()));
        }
        if (formatted_size > 0 && formatted_size <= static_cast<int32_t>(formatted.size())) {
            inference_prompt.assign(formatted.data(), static_cast<size_t>(formatted_size));
            prompt_formatted = true;
        }
    }
    std::vector<llama_token> prompt_tokens(std::max<size_t>(inference_prompt.size() + 16, 64));
    int32_t token_count = llama_tokenize(vocab, inference_prompt.c_str(), static_cast<int32_t>(inference_prompt.size()),
                                         prompt_tokens.data(), static_cast<int32_t>(prompt_tokens.size()), !prompt_formatted, prompt_formatted);
    if (token_count < 0) {
        prompt_tokens.resize(static_cast<size_t>(-token_count));
        token_count = llama_tokenize(vocab, inference_prompt.c_str(), static_cast<int32_t>(inference_prompt.size()),
                                     prompt_tokens.data(), static_cast<int32_t>(prompt_tokens.size()), !prompt_formatted, prompt_formatted);
    }
    if (token_count <= 0) return to_error(env, "تعذّر ترميز نص الإدخال.");
    prompt_tokens.resize(static_cast<size_t>(token_count));

    const uint32_t n_ctx = llama_n_ctx(g_context);
    if (prompt_tokens.size() + 8 >= n_ctx) return to_error(env, "النص أطول من سياق النموذج؛ قسّمه إلى أسطر أقصر.");
    llama_memory_clear(llama_get_memory(g_context), true);

    const uint32_t n_batch = llama_n_batch(g_context);
    if (n_batch == 0) return to_error(env, "حجم دفعة المحرك صفر؛ أعد تحميل النموذج.");
    llama_batch batch = llama_batch_init(static_cast<int32_t>(std::min<uint32_t>(n_batch, static_cast<uint32_t>(token_count))) + 1, 0, 1);
    if (batch.token == nullptr) return to_error(env, "تعذّر تخصيص ذاكرة معالجة الإدخال.");

    // Prefill in bounded slices: the chat/system prompt can itself exceed n_batch.
    for (int32_t offset = 0; offset < token_count;) {
        if (g_cancel_generation.load(std::memory_order_acquire) != cancel_generation) {
            llama_batch_free(batch);
            return to_error(env, "أُلغيت عملية الترجمة أثناء تجهيز السياق.");
        }
        const int32_t count = std::min<int32_t>(static_cast<int32_t>(n_batch), token_count - offset);
        for (int32_t i = 0; i < count; ++i) {
            const int32_t index = offset + i;
            batch.token[i] = prompt_tokens[static_cast<size_t>(index)];
            batch.pos[i] = index;
            batch.n_seq_id[i] = 1;
            batch.seq_id[i][0] = 0;
            batch.logits[i] = (index == token_count - 1);
        }
        batch.n_tokens = count;
        const int decode_rc = llama_decode(g_context, batch);
        if (decode_rc != 0) {
            LOGE("prompt decode failed: rc=%d tokens=%d offset=%d batch=%d ctx=%u", decode_rc, token_count, offset, count, n_ctx);
            llama_batch_free(batch);
            return to_error(env, "فشل المحرك أثناء تجهيز النص (decode=" + std::to_string(decode_rc) + "، tokens=" + std::to_string(token_count) + "). تحقق من الذاكرة أو قصّر النص.");
        }
        offset += count;
    }

    // Translation favors stable decoding over sampling diversity. Greedy decoding avoids
    // the top-k/top-p/temperature/penalty sampling chain on every generated token.
    llama_sampler *sampler = llama_sampler_init_greedy();
    if (sampler == nullptr) {
        llama_batch_free(batch);
        return to_error(env, "تعذّر تهيئة خوارزمية التوليد السريع.");
    }

    std::string output;
    bool reached_eog = false;
    int32_t position = token_count;
    const int32_t limit = std::clamp<int>(max_tokens, 16, 512);
    char piece[1024];
    for (int32_t generated = 0; generated < limit && position < static_cast<int32_t>(n_ctx); ++generated) {
        if (g_cancel_generation.load(std::memory_order_acquire) != cancel_generation) {
            llama_sampler_free(sampler);
            llama_batch_free(batch);
            return to_error(env, "أُلغيت عملية الترجمة بناءً على طلب المستخدم.");
        }
        const llama_token token = llama_sampler_sample(sampler, g_context, -1);
        if (token < 0) {
            llama_sampler_free(sampler);
            llama_batch_free(batch);
            return to_error(env, "تعذّر اختيار الرمز التالي من المحرك؛ أعد تحميل النموذج.");
        }
        llama_sampler_accept(sampler, token);
        if (llama_vocab_is_eog(vocab, token)) { reached_eog = true; break; }
        const int32_t piece_size = llama_token_to_piece(vocab, token, piece, sizeof(piece), 0, true);
        if (piece_size > 0) output.append(piece, static_cast<size_t>(piece_size));
        else if (piece_size < 0) {
            std::vector<char> large_piece(static_cast<size_t>(-piece_size));
            const int32_t actual = llama_token_to_piece(vocab, token, large_piece.data(), static_cast<int32_t>(large_piece.size()), 0, true);
            if (actual > 0) output.append(large_piece.data(), static_cast<size_t>(actual));
        }
        if (position >= static_cast<int32_t>(n_ctx) - 1) break;
        batch.n_tokens = 1;
        batch.token[0] = token;
        batch.pos[0] = position++;
        batch.n_seq_id[0] = 1;
        batch.seq_id[0][0] = 0;
        batch.logits[0] = 1;
        const int decode_rc = llama_decode(g_context, batch);
        if (decode_rc != 0) {
            LOGE("generation decode failed: rc=%d position=%d ctx=%u", decode_rc, position - 1, n_ctx);
            llama_sampler_free(sampler);
            llama_batch_free(batch);
            return to_error(env, "فشل المحرك أثناء توليد الترجمة (decode=" + std::to_string(decode_rc) + "). أعد المحاولة أو قصّر النص.");
        }
    }
    llama_sampler_free(sampler);
    llama_batch_free(batch);
    if (g_cancel_generation.load(std::memory_order_acquire) != cancel_generation) {
        return to_error(env, "أُلغيت عملية الترجمة بناءً على طلب المستخدم.");
    }
    if (output.empty()) return to_error(env, "لم يُنتج النموذج ترجمة. أعد المحاولة أو تحقق من صيغة GGUF.");
    // Some Qwen GGUF revisions do not emit an EOG token within the conservative
    // mobile budget. The generated text is still usable, so never discard it solely
    // because the stop token was absent.
    if (!reached_eog) LOGE("generation reached the mobile limit without EOG; returning %zu generated bytes", output.size());
    return to_java(env, output);
        }();
    } catch (const std::bad_alloc &) {
        return to_error(env, "نفدت الذاكرة الأصلية أثناء الترجمة؛ قصّر النص وأغلق التطبيقات الأخرى.");
    } catch (const std::exception &error) {
        LOGE("native translation exception: %s", error.what());
        return to_error(env, "استثناء أصلي أثناء الترجمة: " + std::string(error.what()));
    } catch (...) {
        return to_error(env, "حدث خطأ أصلي غير معروف أثناء الترجمة.");
    }
}

extern "C" JNIEXPORT void JNICALL
Java_com_aram_pslink_NativeLlama_cancelTranslationNative(JNIEnv *, jobject, jlong new_generation) {
    g_cancel_generation.store(static_cast<uint64_t>(new_generation), std::memory_order_release);
}

extern "C" JNIEXPORT void JNICALL
Java_com_aram_pslink_NativeLlama_unloadModelNative(JNIEnv *, jobject) {
    std::lock_guard<std::mutex> lock(g_mutex);
    if (g_context) { llama_free(g_context); g_context = nullptr; }
    if (g_model) { llama_model_free(g_model); g_model = nullptr; }
}
