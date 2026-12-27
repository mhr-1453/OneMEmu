// OneMEmu — minimal libretro frontend bridging prebuilt cores to the Android app.
//
// The Kotlin side (com.onememu.app.core.OnememuNative) calls:
//   nativeLoadGame(corePath, romPath, romData, systemDir, saveDir)
//   nativeStartGame(callbacks)   -> spawns the emulation thread
//   nativeStopGame() / nativeReset() / nativeSetPaused(paused)
//   nativeSetJoypad(port, mask)
//   nativeSerializeState() / nativeUnserializeState(bytes)
//   nativeSaveSram() / nativeLoadSram(bytes)
//   nativeSetFastForward(enabled) / nativeSetFrameSkip(skip)
//   nativeLastError()             -> human readable failure reason (or null)
//
// The Kotlin callback object must expose:
//   onVideoFrame(ByteBuffer, int, int, long) -> (Ljava/nio/ByteBuffer;IIJ)V
//   onAudio(ByteBuffer, int)             -> (Ljava/nio/ByteBuffer;I)V
//   onAvInfo(double, double, double, int, int) -> (DDDII)V
//   onCoreError(String)                  -> (Ljava/lang/String;)V
//
// Cores are downloaded in CI (scripts/fetch-cores.sh) and are loaded with
// dlopen() from the APK's nativeLibraryDir at runtime.

#include <jni.h>
#include <dlfcn.h>
#include <android/log.h>
#include <signal.h>
#include <fcntl.h>
#include <unistd.h>

#include <atomic>
#include <chrono>
#include <condition_variable>
#include <cstdarg>
#include <cstdio>
#include <cstdint>
#include <cstdlib>
#include <cstring>
#include <deque>
#include <memory>
#include <mutex>
#include <string>
#include <thread>
#include <utility>
#include <vector>

#include "libretro.h"

#define ALOGI(...) __android_log_print(ANDROID_LOG_INFO,  "OneMEmu", __VA_ARGS__)
#define ALOGE(...) __android_log_print(ANDROID_LOG_ERROR, "OneMEmu", __VA_ARGS__)

namespace {

constexpr int kMaxPorts = 4;
constexpr size_t kAudioChunkFrames = 8192;   // per JNI audio callback
constexpr size_t kSampleRingFrames = 4096;   // for single-sample cores

typedef void (*retro_init_t)(void);
typedef void (*retro_deinit_t)(void);
typedef unsigned (*retro_api_version_t)(void);
typedef void (*retro_set_environment_t)(retro_environment_t);
typedef void (*retro_set_video_refresh_t)(retro_video_refresh_t);
typedef void (*retro_set_audio_sample_t)(retro_audio_sample_t);
typedef void (*retro_set_audio_sample_batch_t)(retro_audio_sample_batch_t);
typedef void (*retro_set_input_poll_t)(retro_input_poll_t);
typedef void (*retro_set_input_state_t)(retro_input_state_t);
typedef void (*retro_set_controller_port_device_t)(unsigned port, unsigned device);
typedef void (*retro_reset_t)(void);
typedef void (*retro_run_t)(void);
typedef size_t (*retro_serialize_size_t)(void);
typedef bool (*retro_serialize_t)(void *data, size_t size);
typedef bool (*retro_unserialize_t)(const void *data, size_t size);
typedef bool (*retro_load_game_t)(const struct retro_game_info *game);
typedef void (*retro_unload_game_t)(void);
typedef unsigned (*retro_get_region_t)(void);
typedef void (*retro_get_system_av_info_t)(struct retro_system_av_info *info);
typedef void (*retro_get_system_info_t)(struct retro_system_info *info);
typedef void *(*retro_get_memory_data_t)(unsigned id);
typedef size_t (*retro_get_memory_size_t)(unsigned id);
typedef void (*retro_cheat_reset_t)(void);
typedef void (*retro_cheat_set_t)(unsigned index, bool enabled, const char *code);

JavaVM *g_vm = nullptr;

void *g_handle = nullptr;
bool g_loaded = false;

retro_init_t fn_init = nullptr;
retro_deinit_t fn_deinit = nullptr;
retro_api_version_t fn_api_version = nullptr;
retro_set_environment_t fn_set_environment = nullptr;
retro_set_video_refresh_t fn_set_video_refresh = nullptr;
retro_set_audio_sample_t fn_set_audio_sample = nullptr;
retro_set_audio_sample_batch_t fn_set_audio_sample_batch = nullptr;
retro_set_input_poll_t fn_set_input_poll = nullptr;
retro_set_input_state_t fn_set_input_state = nullptr;
retro_set_controller_port_device_t fn_set_controller_port_device = nullptr;
retro_reset_t fn_reset = nullptr;
retro_run_t fn_run = nullptr;
retro_serialize_size_t fn_serialize_size = nullptr;
retro_serialize_t fn_serialize = nullptr;
retro_unserialize_t fn_unserialize = nullptr;
retro_load_game_t fn_load_game = nullptr;
retro_unload_game_t fn_unload_game = nullptr;
retro_get_region_t fn_get_region = nullptr;
retro_get_system_av_info_t fn_get_system_av_info = nullptr;
retro_get_system_info_t fn_get_system_info = nullptr;
retro_get_memory_data_t fn_get_memory_data = nullptr;
retro_get_memory_size_t fn_get_memory_size = nullptr;
retro_cheat_reset_t fn_cheat_reset = nullptr;
retro_cheat_set_t fn_cheat_set = nullptr;

retro_system_av_info g_av_info{};
enum retro_pixel_format g_pixel_format = RETRO_PIXEL_FORMAT_0RGB1555;
std::string g_system_dir;
std::string g_save_dir;
std::string g_rom_path;
std::vector<uint8_t> g_rom_data;
std::string g_last_error;
std::string g_crash_report_path;
bool g_crash_handler_installed = false;

std::mutex g_state_mutex;
std::atomic<bool> g_running{false};
std::atomic<bool> g_paused{false};
std::atomic<bool> g_fast_forward{false};
std::atomic<int> g_frame_skip{0};
std::atomic<bool> g_shutdown_requested{false};
enum class CoreCommandType {
    Reset,
    Serialize,
    Unserialize,
    SaveSram,
    LoadSram,
    CheatReset,
    CheatSet
};

struct CoreCommand {
    explicit CoreCommand(CoreCommandType type) : type(type) {}

    CoreCommandType type;
    std::vector<uint8_t> input;
    std::vector<uint8_t> output;
    unsigned cheatIndex = 0;
    bool cheatEnabled = false;
    std::string cheatCode;
    std::mutex mutex;
    std::condition_variable completed;
    bool running = false;
    bool cancelled = false;
    bool done = false;
    bool success = false;
};

std::mutex g_core_command_mutex;
std::deque<std::shared_ptr<CoreCommand>> g_core_commands;
std::thread g_thread;
std::atomic<uint32_t> g_joypad[kMaxPorts] = {};

// Video output (two direct ByteBuffers, double buffered: the core draws into
// the draw slot while Kotlin reads the present slot; the slots are swapped
// after every presented frame so Kotlin never reads while the core writes).
uint8_t *g_draw_ptr = nullptr;
uint8_t *g_present_ptr = nullptr;
size_t g_draw_cap = 0;
size_t g_present_cap = 0;
jobject g_draw_buf = nullptr;
jobject g_present_buf = nullptr;
unsigned g_frame_w = 0;
unsigned g_frame_h = 0;
bool g_frame_ready = false;
uint32_t g_present_counter = 0;
std::mutex g_present_mutex;
bool g_present_busy = false;
uint64_t g_present_frame_id = 0;

void invalidate_present_state() {
    std::lock_guard<std::mutex> lock(g_present_mutex);
    g_present_busy = false;
    ++g_present_frame_id;
}

// Every retired allocation stays alive until the core is unloaded:
// DirectByteBuffers created with NewDirectByteBuffer do not own their memory,
// so old allocations are kept while Kotlin may still hold a reference.
std::vector<uint8_t *> g_frame_allocs;

// Audio output
int16_t *g_audio_ptr = nullptr;
size_t g_audio_cap_frames = 0;
jobject g_audio_buf = nullptr;
int16_t g_sample_ring[kSampleRingFrames * 2];
size_t g_sample_count = 0;
bool g_audio_ok = true;

// JNI callback bridge
jobject g_bridge_obj = nullptr;
jmethodID g_mid_video = nullptr;
jmethodID g_mid_audio = nullptr;
jmethodID g_mid_avinfo = nullptr;
jmethodID g_mid_error = nullptr;

void set_error(const char *fmt, ...) {
    char buffer[512];
    va_list ap;
    va_start(ap, fmt);
    vsnprintf(buffer, sizeof(buffer), fmt, ap);
    va_end(ap);
    g_last_error = buffer;
    ALOGE("%s", buffer);
}

void crash_handler(int sig, siginfo_t *info, void *) {
    void *address_ptr = info ? info->si_addr : nullptr;
    uintptr_t address = reinterpret_cast<uintptr_t>(address_ptr);
    uint32_t hash = 2166136261u;
    hash = (hash ^ static_cast<uint32_t>(sig)) * 16777619u;
    for (size_t i = 0; i < sizeof(address); ++i) {
        hash = (hash ^ static_cast<uint32_t>((address >> (i * 8)) & 0xffu)) * 16777619u;
    }
    char report[1024];
    int length = snprintf(
        report, sizeof(report),
        "error_code: ONEMEMU-NATIVE-SIG%d-%08X\nsignal: %d\naddress: %p\n",
        sig, static_cast<unsigned>(hash), sig, address_ptr);
    if (length > 0 && !g_crash_report_path.empty()) {
        size_t size = static_cast<size_t>(length);
        if (size > sizeof(report)) size = sizeof(report);
        int fd = open(g_crash_report_path.c_str(), O_WRONLY | O_CREAT | O_TRUNC, 0600);
        if (fd >= 0) {
            write(fd, report, size);
            close(fd);
        }
    }
    signal(sig, SIG_DFL);
    raise(sig);
    _exit(128 + sig);
}

void install_crash_handler() {
    if (g_crash_handler_installed) return;
    struct sigaction action {};
    action.sa_sigaction = crash_handler;
    sigemptyset(&action.sa_mask);
    action.sa_flags = SA_SIGINFO;
    sigaction(SIGSEGV, &action, nullptr);
    sigaction(SIGABRT, &action, nullptr);
#ifdef SIGBUS
    sigaction(SIGBUS, &action, nullptr);
#endif
    sigaction(SIGFPE, &action, nullptr);
    sigaction(SIGILL, &action, nullptr);
    g_crash_handler_installed = true;
}

std::string jstring_to_std(JNIEnv *env, jstring value) {
    if (!value) return std::string();
    const char *chars = env->GetStringUTFChars(value, nullptr);
    std::string out = chars ? chars : "";
    if (chars) env->ReleaseStringUTFChars(value, chars);
    return out;
}

JNIEnv *jni_env() {
    if (!g_vm) return nullptr;
    JNIEnv *env = nullptr;
    if (g_vm->GetEnv(reinterpret_cast<void **>(&env), JNI_VERSION_1_6) == JNI_OK) {
        return env;
    }
    JavaVMAttachArgs args{};
    args.version = JNI_VERSION_1_6;
    args.name = const_cast<char *>("OneMEmuCore");
    if (g_vm->AttachCurrentThread(&env, &args) == JNI_OK) {
        return env;
    }
    return nullptr;
}

void clear_exception(JNIEnv *env) {
    if (env && env->ExceptionCheck()) {
        env->ExceptionClear();
    }
}

void notify_av_info(JNIEnv *env);
void ensure_frame_buffer(unsigned width, unsigned height);

void core_log(enum retro_log_level level, const char *fmt, ...) {
    (void)level;
    char buffer[1024];
    va_list ap;
    va_start(ap, fmt);
    vsnprintf(buffer, sizeof(buffer), fmt, ap);
    va_end(ap);
    __android_log_print(ANDROID_LOG_INFO, "OneMEmuCore", "%s", buffer);
}

// ---------------------------------------------------------------------------
// libretro callbacks
// ---------------------------------------------------------------------------

bool environment_cb(unsigned cmd, void *data) {
    switch (cmd) {
        case RETRO_ENVIRONMENT_GET_OVERSCAN:
            *static_cast<bool *>(data) = false;
            return true;
        case RETRO_ENVIRONMENT_GET_CAN_DUPE:
            *static_cast<bool *>(data) = true;
            return true;
        case RETRO_ENVIRONMENT_SET_MESSAGE:
            return true;  // messages ignored, never crash on them
        case RETRO_ENVIRONMENT_SHUTDOWN:
            g_shutdown_requested.store(true);
            return true;
        case RETRO_ENVIRONMENT_SET_PERFORMANCE_LEVEL:
            return true;
        case RETRO_ENVIRONMENT_GET_SYSTEM_DIRECTORY:
            *static_cast<const char **>(data) = g_system_dir.c_str();
            return true;
        case RETRO_ENVIRONMENT_SET_PIXEL_FORMAT:
            g_pixel_format = *static_cast<const enum retro_pixel_format *>(data);
            ALOGI("pixel format set to %d", static_cast<int>(g_pixel_format));
            return true;
        case RETRO_ENVIRONMENT_SET_INPUT_DESCRIPTORS:
            return true;
        case RETRO_ENVIRONMENT_SET_HW_RENDER:
            return false;  // software rendering only
        case RETRO_ENVIRONMENT_GET_VARIABLE:
            return false;  // let cores apply their defaults
        case RETRO_ENVIRONMENT_SET_VARIABLES:
            return true;
        case RETRO_ENVIRONMENT_GET_VARIABLE_UPDATE:
            *static_cast<bool *>(data) = false;
            return true;
        case RETRO_ENVIRONMENT_SET_SUPPORT_NO_GAME:
            return true;
        case RETRO_ENVIRONMENT_GET_LIBRETRO_PATH:
            return false;
        case RETRO_ENVIRONMENT_GET_INPUT_DEVICE_CAPABILITIES:
            return false;  // cores then query plain joypad state
        case RETRO_ENVIRONMENT_GET_LOG_INTERFACE:
            static_cast<struct retro_log_callback *>(data)->log = core_log;
            return true;
        case RETRO_ENVIRONMENT_GET_CORE_ASSETS_DIRECTORY:
            return false;  // cores fall back to the system directory
        case RETRO_ENVIRONMENT_GET_SAVE_DIRECTORY:
            *static_cast<const char **>(data) = g_save_dir.c_str();
            return true;
        case RETRO_ENVIRONMENT_SET_SYSTEM_AV_INFO:
            g_av_info = *static_cast<const struct retro_system_av_info *>(data);
            notify_av_info(jni_env());
            ensure_frame_buffer(
                g_av_info.geometry.max_width ? g_av_info.geometry.max_width
                                             : g_av_info.geometry.base_width,
                g_av_info.geometry.max_height ? g_av_info.geometry.max_height
                                              : g_av_info.geometry.base_height);
            return true;
        case RETRO_ENVIRONMENT_SET_PROC_ADDRESS_CALLBACK:
            return false;
        case RETRO_ENVIRONMENT_SET_GEOMETRY:
            g_av_info.geometry = *static_cast<const struct retro_game_geometry *>(data);
            notify_av_info(jni_env());
            return true;
        case RETRO_ENVIRONMENT_GET_CURRENT_SOFTWARE_FRAMEBUFFER:
            return false;
        case RETRO_ENVIRONMENT_GET_INPUT_BITMASKS:
            return true;
        default:
            return false;
    }
}

void ensure_slot(uint8_t **ptr, jobject *buf, size_t *cap, size_t needed, JNIEnv *env) {
    if (*ptr && *cap >= needed) return;
    uint8_t *next = static_cast<uint8_t *>(malloc(needed));
    if (!next) return;  // keep the old slot; convert_frame guards the capacity
    if (*ptr) g_frame_allocs.push_back(*ptr);
    *ptr = next;
    *cap = needed;
    if (!env) return;
    if (*buf) {
        env->DeleteGlobalRef(*buf);
        *buf = nullptr;
    }
    jobject local = env->NewDirectByteBuffer(*ptr, static_cast<jlong>(needed));
    if (local) {
        *buf = env->NewGlobalRef(local);
        env->DeleteLocalRef(local);
    }
}

void ensure_frame_buffer(unsigned width, unsigned height) {
    if (width == 0 || height == 0) return;
    const size_t needed = static_cast<size_t>(width) * height * 4 + 64;
    JNIEnv *env = jni_env();
    ensure_slot(&g_draw_ptr, &g_draw_buf, &g_draw_cap, needed, env);
    ensure_slot(&g_present_ptr, &g_present_buf, &g_present_cap, needed, env);
}

void convert_frame(uint8_t *dst, const void *data, unsigned width, unsigned height, size_t pitch) {
    if (!dst) return;
    const size_t min_cap = static_cast<size_t>(width) * height * 4;
    if (g_draw_cap < min_cap) return;

    const uint8_t *src = static_cast<const uint8_t *>(data);

    switch (g_pixel_format) {
        case RETRO_PIXEL_FORMAT_XRGB8888: {
            for (unsigned y = 0; y < height; ++y) {
                const uint8_t *row = src + y * pitch;
                uint8_t *out = dst + y * width * 4;
                for (unsigned x = 0; x < width; ++x) {
                    out[x * 4 + 0] = row[x * 4 + 2];  // R
                    out[x * 4 + 1] = row[x * 4 + 1];  // G
                    out[x * 4 + 2] = row[x * 4 + 0];  // B
                    out[x * 4 + 3] = 0xFF;            // A
                }
            }
            break;
        }
        case RETRO_PIXEL_FORMAT_RGB565: {
            for (unsigned y = 0; y < height; ++y) {
                const uint16_t *row =
                    reinterpret_cast<const uint16_t *>(src + y * pitch);
                uint8_t *out = dst + y * width * 4;
                for (unsigned x = 0; x < width; ++x) {
                    const uint16_t p = row[x];
                    const uint8_t r5 = static_cast<uint8_t>((p >> 11) & 0x1F);
                    const uint8_t g6 = static_cast<uint8_t>((p >> 5) & 0x3F);
                    const uint8_t b5 = static_cast<uint8_t>(p & 0x1F);
                    out[x * 4 + 0] = static_cast<uint8_t>((r5 << 3) | (r5 >> 2));
                    out[x * 4 + 1] = static_cast<uint8_t>((g6 << 2) | (g6 >> 4));
                    out[x * 4 + 2] = static_cast<uint8_t>((b5 << 3) | (b5 >> 2));
                    out[x * 4 + 3] = 0xFF;
                }
            }
            break;
        }
        default: {  // RETRO_PIXEL_FORMAT_0RGB1555
            for (unsigned y = 0; y < height; ++y) {
                const uint16_t *row =
                    reinterpret_cast<const uint16_t *>(src + y * pitch);
                uint8_t *out = dst + y * width * 4;
                for (unsigned x = 0; x < width; ++x) {
                    const uint16_t p = row[x];
                    const uint8_t r5 = static_cast<uint8_t>((p >> 10) & 0x1F);
                    const uint8_t g5 = static_cast<uint8_t>((p >> 5) & 0x1F);
                    const uint8_t b5 = static_cast<uint8_t>(p & 0x1F);
                    out[x * 4 + 0] = static_cast<uint8_t>((r5 << 3) | (r5 >> 2));
                    out[x * 4 + 1] = static_cast<uint8_t>((g5 << 3) | (g5 >> 2));
                    out[x * 4 + 2] = static_cast<uint8_t>((b5 << 3) | (b5 >> 2));
                    out[x * 4 + 3] = 0xFF;
                }
            }
            break;
        }
    }
}

void video_refresh_cb(const void *data, unsigned width, unsigned height, size_t pitch) {
    if (!data || width == 0 || height == 0) return;  // dupe frame
    ensure_frame_buffer(width, height);
    convert_frame(g_draw_ptr, data, width, height, pitch);
    g_frame_w = width;
    g_frame_h = height;
    g_frame_ready = true;
}

void push_audio(JNIEnv *env, const int16_t *data, size_t frames) {
    if (!env || !g_bridge_obj || !g_mid_audio || !g_audio_buf || !g_audio_ok) return;
    size_t offset = 0;
    while (offset < frames) {
        size_t chunk = frames - offset;
        if (chunk > g_audio_cap_frames) chunk = g_audio_cap_frames;
        std::memcpy(g_audio_ptr, data + offset * 2, chunk * 2 * sizeof(int16_t));
        env->CallVoidMethod(g_bridge_obj, g_mid_audio, g_audio_buf,
                            static_cast<jint>(chunk));
        if (env->ExceptionCheck()) {
            env->ExceptionClear();
            g_audio_ok = false;
            ALOGE("audio callback disabled after exception");
            return;
        }
        offset += chunk;
    }
}

void audio_sample_cb(int16_t left, int16_t right) {
    if (g_sample_count < kSampleRingFrames) {
        g_sample_ring[g_sample_count * 2 + 0] = left;
        g_sample_ring[g_sample_count * 2 + 1] = right;
        ++g_sample_count;
    }
}

size_t audio_batch_cb(const int16_t *data, size_t frames) {
    JNIEnv *env = jni_env();
    if (!env || frames == 0) return frames;
    push_audio(env, data, frames);
    return frames;
}

void input_poll_cb() {}

int16_t input_state_cb(unsigned port, unsigned device, unsigned index, unsigned id) {
    if (port >= kMaxPorts) return 0;
    if (device != RETRO_DEVICE_JOYPAD || index != 0) return 0;
    const uint32_t mask = g_joypad[port].load(std::memory_order_relaxed);
    if (id == RETRO_DEVICE_ID_JOYPAD_MASK) {
        return static_cast<int16_t>(mask & 0xFFFF);
    }
    return static_cast<int16_t>((mask >> id) & 1u);
}

// ---------------------------------------------------------------------------
// Bridge helpers
// ---------------------------------------------------------------------------

void ensure_audio_buffer(JNIEnv *env) {
    if (g_audio_ptr || !env) return;
    const size_t bytes = kAudioChunkFrames * 2 * sizeof(int16_t);
    g_audio_ptr = static_cast<int16_t *>(malloc(bytes));
    if (!g_audio_ptr) return;
    g_audio_cap_frames = kAudioChunkFrames;
    jobject local = env->NewDirectByteBuffer(g_audio_ptr, static_cast<jlong>(bytes));
    if (local) {
        g_audio_buf = env->NewGlobalRef(local);
        env->DeleteLocalRef(local);
    }
}

void notify_av_info(JNIEnv *env) {
    if (!env || !g_bridge_obj || !g_mid_avinfo) return;
    double aspect = g_av_info.geometry.aspect_ratio;
    if (aspect <= 0.0 && g_av_info.geometry.base_height > 0) {
        aspect = static_cast<double>(g_av_info.geometry.base_width) /
                 static_cast<double>(g_av_info.geometry.base_height);
    }
    env->CallVoidMethod(g_bridge_obj, g_mid_avinfo, g_av_info.timing.fps,
                        g_av_info.timing.sample_rate, aspect,
                        static_cast<jint>(g_av_info.geometry.max_width),
                        static_cast<jint>(g_av_info.geometry.max_height));
    clear_exception(env);
}

void finish_core_command(const std::shared_ptr<CoreCommand>& command, bool success) {
    {
        std::lock_guard<std::mutex> lock(command->mutex);
        command->running = false;
        command->done = true;
        command->success = success;
    }
    command->completed.notify_one();
}

void execute_core_command(const std::shared_ptr<CoreCommand>& command) {
    {
        std::lock_guard<std::mutex> lock(command->mutex);
        if (command->cancelled || command->done) {
            command->done = true;
            command->success = false;
            command->completed.notify_one();
            return;
        }
        command->running = true;
    }

    bool success = false;
    try {
        switch (command->type) {
            case CoreCommandType::Reset:
                if (fn_reset) {
                    fn_reset();
                    success = true;
                }
                break;
            case CoreCommandType::Serialize: {
                if (!fn_serialize_size || !fn_serialize) break;
                const size_t size = fn_serialize_size();
                if (size == 0 || size >= (64u << 20)) break;
                command->output.resize(size);
                success = fn_serialize(command->output.data(), size);
                if (!success) command->output.clear();
                break;
            }
            case CoreCommandType::Unserialize:
                if (fn_unserialize && !command->input.empty()) {
                    success = fn_unserialize(command->input.data(), command->input.size());
                }
                break;
            case CoreCommandType::SaveSram: {
                if (!fn_get_memory_data || !fn_get_memory_size) break;
                void *data = fn_get_memory_data(RETRO_MEMORY_SAVE_RAM);
                const size_t size = fn_get_memory_size(RETRO_MEMORY_SAVE_RAM);
                if (!data || size == 0 || size >= (64u << 20)) break;
                command->output.resize(size);
                std::memcpy(command->output.data(), data, size);
                success = true;
                break;
            }
            case CoreCommandType::LoadSram: {
                if (!fn_get_memory_data || !fn_get_memory_size || command->input.empty()) break;
                void *dst = fn_get_memory_data(RETRO_MEMORY_SAVE_RAM);
                const size_t size = fn_get_memory_size(RETRO_MEMORY_SAVE_RAM);
                if (!dst || size == 0) break;
                const size_t count = command->input.size() < size ? command->input.size() : size;
                std::memcpy(dst, command->input.data(), count);
                success = true;
                break;
            }
            case CoreCommandType::CheatReset:
                if (fn_cheat_reset) {
                    fn_cheat_reset();
                    success = true;
                }
                break;
            case CoreCommandType::CheatSet:
                if (fn_cheat_set) {
                    fn_cheat_set(command->cheatIndex, command->cheatEnabled, command->cheatCode.c_str());
                    success = true;
                }
                break;
        }
    } catch (...) {
        success = false;
        command->output.clear();
    }
    finish_core_command(command, success);
}

void drain_core_commands() {
    std::deque<std::shared_ptr<CoreCommand>> commands;
    {
        std::lock_guard<std::mutex> lock(g_core_command_mutex);
        commands.swap(g_core_commands);
    }
    for (const auto& command : commands) {
        execute_core_command(command);
    }
}

void cancel_pending_core_commands() {
    std::deque<std::shared_ptr<CoreCommand>> commands;
    {
        std::lock_guard<std::mutex> lock(g_core_command_mutex);
        commands.swap(g_core_commands);
    }
    for (const auto& command : commands) {
        {
            std::lock_guard<std::mutex> lock(command->mutex);
            if (!command->done && !command->running) {
                command->cancelled = true;
                command->done = true;
                command->success = false;
            }
        }
        command->completed.notify_one();
    }
}

bool run_core_command(const std::shared_ptr<CoreCommand>& command) {
    if (g_shutdown_requested.load(std::memory_order_acquire)) return false;
    if (!g_running.load(std::memory_order_acquire)) {
        execute_core_command(command);
    } else {
        {
            std::lock_guard<std::mutex> lock(g_core_command_mutex);
            if (!g_running.load(std::memory_order_acquire)) return false;
            g_core_commands.push_back(command);
        }
        std::unique_lock<std::mutex> lock(command->mutex);
        const bool completed = command->completed.wait_for(
            lock, std::chrono::seconds(1), [&command] { return command->done; });
        if (!completed) {
            if (!command->running) command->cancelled = true;
            return false;
        }
        if (!command->success || command->cancelled) return false;
    }
    std::lock_guard<std::mutex> lock(command->mutex);
    return command->success && !command->cancelled;
}

void unload_core_locked(JNIEnv *env) {
    g_running.store(false);
    if (g_thread.joinable()) g_thread.join();
    cancel_pending_core_commands();
    invalidate_present_state();
    if (g_loaded) {
        if (fn_unload_game) fn_unload_game();
        if (fn_deinit) fn_deinit();
        g_loaded = false;
    }
    if (g_handle) {
        dlclose(g_handle);
        g_handle = nullptr;
    }
    fn_init = nullptr;
    fn_deinit = nullptr;
    fn_api_version = nullptr;
    fn_set_environment = nullptr;
    fn_set_video_refresh = nullptr;
    fn_set_audio_sample = nullptr;
    fn_set_audio_sample_batch = nullptr;
    fn_set_input_poll = nullptr;
    fn_set_input_state = nullptr;
    fn_set_controller_port_device = nullptr;
    fn_reset = nullptr;
    fn_run = nullptr;
    fn_serialize_size = nullptr;
    fn_serialize = nullptr;
    fn_unserialize = nullptr;
    fn_load_game = nullptr;
    fn_unload_game = nullptr;
    fn_get_region = nullptr;
    fn_get_system_av_info = nullptr;
    fn_get_system_info = nullptr;
    fn_get_memory_data = nullptr;
    fn_get_memory_size = nullptr;
    fn_cheat_reset = nullptr;
    fn_cheat_set = nullptr;

    if (env) {
        if (g_draw_buf) env->DeleteGlobalRef(g_draw_buf);
        if (g_present_buf) env->DeleteGlobalRef(g_present_buf);
        if (g_audio_buf) env->DeleteGlobalRef(g_audio_buf);
        if (g_bridge_obj) env->DeleteGlobalRef(g_bridge_obj);
    }
    g_draw_buf = nullptr;
    g_present_buf = nullptr;
    for (uint8_t *alloc : g_frame_allocs) {
        free(alloc);
    }
    g_frame_allocs.clear();
    free(g_draw_ptr);
    g_draw_ptr = nullptr;
    g_draw_cap = 0;
    free(g_present_ptr);
    g_present_ptr = nullptr;
    g_present_cap = 0;
    g_audio_buf = nullptr;
    free(g_audio_ptr);
    g_audio_ptr = nullptr;
    g_audio_cap_frames = 0;
    g_bridge_obj = nullptr;
    g_mid_video = nullptr;
    g_mid_audio = nullptr;
    g_mid_avinfo = nullptr;
    g_mid_error = nullptr;

    g_sample_count = 0;
    g_frame_ready = false;
    g_present_counter = 0;
    g_frame_w = 0;
    g_frame_h = 0;
    g_pixel_format = RETRO_PIXEL_FORMAT_0RGB1555;
    g_shutdown_requested.store(false);
    g_paused.store(false, std::memory_order_relaxed);
    g_fast_forward.store(false);
    g_frame_skip.store(0);
    g_audio_ok = true;
    g_rom_data.clear();
    for (int i = 0; i < kMaxPorts; ++i) g_joypad[i].store(0);
}

void run_loop() {
    JNIEnv *env = jni_env();
    if (!env) {
        {
            std::lock_guard<std::mutex> lock(g_core_command_mutex);
            g_running.store(false);
        }
        cancel_pending_core_commands();
        ALOGE("failed to attach emulation thread");
        return;
    }
    const double fps = (g_av_info.timing.fps > 1.0) ? g_av_info.timing.fps : 60.0;
    const std::chrono::microseconds frame_duration(
        static_cast<int64_t>(1000000.0 / fps));
    auto next_frame = std::chrono::steady_clock::now();

    ALOGI("emulation thread started (%.3f fps)", fps);

    while (g_running.load(std::memory_order_relaxed)) {
        if (g_shutdown_requested.load(std::memory_order_relaxed)) {
            ALOGI("core requested shutdown");
            break;
        }
        drain_core_commands();
        if (g_shutdown_requested.load(std::memory_order_relaxed)) {
            ALOGI("core requested shutdown");
            break;
        }

        if (g_paused.load(std::memory_order_relaxed)) {
            std::this_thread::sleep_for(std::chrono::milliseconds(5));
            next_frame = std::chrono::steady_clock::now() + frame_duration;
            continue;
        }

        fn_run();

        if (!g_running.load(std::memory_order_relaxed)) break;
        if (g_shutdown_requested.load(std::memory_order_relaxed)) {
            ALOGI("core requested shutdown");
            break;
        }
        drain_core_commands();

        if (g_frame_ready && g_bridge_obj && g_mid_video && g_draw_buf &&
            g_present_buf && g_draw_ptr && g_present_ptr) {
            g_frame_ready = false;
            ++g_present_counter;
            const int skip = g_frame_skip.load(std::memory_order_relaxed);
            const bool present =
                skip <= 0 ||
                (g_present_counter % static_cast<uint32_t>(skip + 1)) == 0;
            if (present) {
                bool present_now = false;
                uint64_t frame_id = 0;
                {
                    std::lock_guard<std::mutex> lock(g_present_mutex);
                    if (!g_present_busy) {
                        std::swap(g_draw_ptr, g_present_ptr);
                        std::swap(g_draw_buf, g_present_buf);
                        std::swap(g_draw_cap, g_present_cap);
                        frame_id = ++g_present_frame_id;
                        g_present_busy = true;
                        present_now = true;
                    }
                }
                if (present_now) {
                    env->CallVoidMethod(g_bridge_obj, g_mid_video, g_present_buf,
                                        static_cast<jint>(g_frame_w),
                                        static_cast<jint>(g_frame_h),
                                        static_cast<jlong>(frame_id));
                    if (env->ExceptionCheck()) {
                        {
                            std::lock_guard<std::mutex> lock(g_present_mutex);
                            if (g_present_frame_id == frame_id) {
                                g_present_busy = false;
                            }
                        }
                        clear_exception(env);
                    }
                }
            }
        }

        if (g_sample_count > 0) {
            push_audio(env, g_sample_ring, g_sample_count);
            g_sample_count = 0;
        }

        if (g_fast_forward.load(std::memory_order_relaxed)) {
            // Run as fast as the core allows; no frame pacing.
            std::this_thread::yield();
        } else {
            next_frame += frame_duration;
            auto now = std::chrono::steady_clock::now();
            if (next_frame + std::chrono::milliseconds(60) < now) {
                next_frame = now + frame_duration;
            } else {
                std::this_thread::sleep_until(next_frame);
            }
        }
    }

    {
        std::lock_guard<std::mutex> lock(g_core_command_mutex);
        g_running.store(false);
    }
    cancel_pending_core_commands();
    if (g_vm) g_vm->DetachCurrentThread();
}

}  // namespace

// ---------------------------------------------------------------------------
// JNI entry points
// ---------------------------------------------------------------------------

extern "C" JNIEXPORT jint JNICALL JNI_OnLoad(JavaVM *vm, void * /*reserved*/) {
    g_vm = vm;
    return JNI_VERSION_1_6;
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_onememu_app_core_OnememuNative_nativeLoadGame(
    JNIEnv *env, jobject /*thiz*/, jstring core_path, jstring rom_path,
    jbyteArray rom_data, jstring system_dir, jstring save_dir) {
    std::lock_guard<std::mutex> lock(g_state_mutex);
    unload_core_locked(env);
    g_last_error.clear();

    g_system_dir = jstring_to_std(env, system_dir);
    g_save_dir = jstring_to_std(env, save_dir);
    const std::string core = jstring_to_std(env, core_path);
    g_rom_path = jstring_to_std(env, rom_path);

    if (core.empty() || g_rom_path.empty()) {
        set_error("Core path or ROM path missing");
        return JNI_FALSE;
    }

    g_handle = dlopen(core.c_str(), RTLD_NOW | RTLD_LOCAL);
    if (!g_handle) {
        set_error("Core load failed (dlopen): %s", dlerror());
        return JNI_FALSE;
    }

#define LOAD_SYM(field, name)                                        \
    do {                                                             \
        *(void **)(&field) = dlsym(g_handle, name);                  \
        if (!field) {                                                \
            set_error("Core is missing libretro symbol: %s", name);  \
            unload_core_locked(env);                                 \
            return JNI_FALSE;                                        \
        }                                                            \
    } while (0)

    LOAD_SYM(fn_init, "retro_init");
    LOAD_SYM(fn_deinit, "retro_deinit");
    LOAD_SYM(fn_api_version, "retro_api_version");
    LOAD_SYM(fn_set_environment, "retro_set_environment");
    LOAD_SYM(fn_set_video_refresh, "retro_set_video_refresh");
    LOAD_SYM(fn_set_audio_sample, "retro_set_audio_sample");
    LOAD_SYM(fn_set_audio_sample_batch, "retro_set_audio_sample_batch");
    LOAD_SYM(fn_set_input_poll, "retro_set_input_poll");
    LOAD_SYM(fn_set_input_state, "retro_set_input_state");
    LOAD_SYM(fn_set_controller_port_device, "retro_set_controller_port_device");
    LOAD_SYM(fn_reset, "retro_reset");
    LOAD_SYM(fn_run, "retro_run");
    LOAD_SYM(fn_serialize_size, "retro_serialize_size");
    LOAD_SYM(fn_serialize, "retro_serialize");
    LOAD_SYM(fn_unserialize, "retro_unserialize");
    LOAD_SYM(fn_load_game, "retro_load_game");
    LOAD_SYM(fn_unload_game, "retro_unload_game");
    LOAD_SYM(fn_get_region, "retro_get_region");
    LOAD_SYM(fn_get_system_av_info, "retro_get_system_av_info");
    LOAD_SYM(fn_get_system_info, "retro_get_system_info");
    LOAD_SYM(fn_get_memory_data, "retro_get_memory_data");
    LOAD_SYM(fn_get_memory_size, "retro_get_memory_size");
#undef LOAD_SYM

    fn_cheat_reset = reinterpret_cast<retro_cheat_reset_t>(dlsym(g_handle, "retro_cheat_reset"));
    fn_cheat_set = reinterpret_cast<retro_cheat_set_t>(dlsym(g_handle, "retro_cheat_set"));

    (void)fn_get_region;

    fn_set_environment(environment_cb);
    fn_set_video_refresh(video_refresh_cb);
    fn_set_audio_sample(audio_sample_cb);
    fn_set_audio_sample_batch(audio_batch_cb);
    fn_set_input_poll(input_poll_cb);
    fn_set_input_state(input_state_cb);
    fn_init();

    const unsigned api_version = fn_api_version();
    if (api_version != RETRO_API_VERSION) {
        set_error("Core API version %u not supported", api_version);
        unload_core_locked(env);
        return JNI_FALSE;
    }

    struct retro_system_info info{};
    fn_get_system_info(&info);
    ALOGI("core: %s %s (extensions: %s, need_fullpath: %d)",
          info.library_name ? info.library_name : "?",
          info.library_version ? info.library_version : "?",
          info.valid_extensions ? info.valid_extensions : "?",
          info.need_fullpath ? 1 : 0);

    const jsize rom_len = env->GetArrayLength(rom_data);
    if (rom_len > 0) {
        g_rom_data.resize(static_cast<size_t>(rom_len));
        env->GetByteArrayRegion(rom_data, 0, rom_len,
                                reinterpret_cast<jbyte *>(g_rom_data.data()));
    }

    struct retro_game_info game{};
    game.path = g_rom_path.c_str();
    if (!info.need_fullpath && !g_rom_data.empty()) {
        game.data = g_rom_data.data();
        game.size = g_rom_data.size();
    }

    if (!fn_load_game(&game)) {
        set_error("Could not load ROM with core %s",
                  info.library_name ? info.library_name : core.c_str());
        unload_core_locked(env);
        return JNI_FALSE;
    }

    fn_get_system_av_info(&g_av_info);
    ALOGI("av info: %ux%u (max %ux%u) fps %.3f sample rate %.0f",
          g_av_info.geometry.base_width, g_av_info.geometry.base_height,
          g_av_info.geometry.max_width, g_av_info.geometry.max_height,
          g_av_info.timing.fps, g_av_info.timing.sample_rate);

    ensure_frame_buffer(
        g_av_info.geometry.max_width ? g_av_info.geometry.max_width
                                     : g_av_info.geometry.base_width,
        g_av_info.geometry.max_height ? g_av_info.geometry.max_height
                                      : g_av_info.geometry.base_height);
    ensure_audio_buffer(env);
    fn_set_controller_port_device(0, RETRO_DEVICE_JOYPAD);

    g_loaded = true;
    g_last_error.clear();
    return JNI_TRUE;
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_onememu_app_core_OnememuNative_nativeStartGame(JNIEnv *env,
                                                        jobject /*thiz*/,
                                                        jobject callbacks) {
    std::lock_guard<std::mutex> lock(g_state_mutex);
    if (!g_loaded) {
        set_error("No game loaded before start");
        return JNI_FALSE;
    }
    if (g_running.load()) return JNI_TRUE;
    if (g_thread.joinable()) g_thread.join();
    cancel_pending_core_commands();
    invalidate_present_state();

    if (g_bridge_obj) {
        env->DeleteGlobalRef(g_bridge_obj);
        g_bridge_obj = nullptr;
    }
    g_bridge_obj = env->NewGlobalRef(callbacks);
    if (!g_bridge_obj) {
        set_error("Could not register emulator callbacks");
        return JNI_FALSE;
    }

    jclass cls = env->GetObjectClass(callbacks);
    g_mid_video = env->GetMethodID(cls, "onVideoFrame", "(Ljava/nio/ByteBuffer;IIJ)V");
    clear_exception(env);
    g_mid_audio = env->GetMethodID(cls, "onAudio", "(Ljava/nio/ByteBuffer;I)V");
    clear_exception(env);
    g_mid_avinfo = env->GetMethodID(cls, "onAvInfo", "(DDDII)V");
    clear_exception(env);
    g_mid_error = env->GetMethodID(cls, "onCoreError", "(Ljava/lang/String;)V");
    clear_exception(env);
    env->DeleteLocalRef(cls);
    if (!g_mid_video || !g_mid_audio || !g_mid_avinfo || !g_mid_error) {
        ALOGE("failed to resolve callback methods");
        set_error("Could not resolve emulator callback methods");
        return JNI_FALSE;
    }

    // Deliver the AV info now that the bridge is registered: without this the
    // Kotlin side never learns the sample rate and the audio track is never
    // created (the core announced it before callbacks existed).
    notify_av_info(env);

    g_shutdown_requested.store(false);
    g_paused.store(false, std::memory_order_relaxed);
    g_running.store(true);
    try {
        g_thread = std::thread(run_loop);
    } catch (...) {
        g_running.store(false);
        set_error("Could not start emulation thread");
        return JNI_FALSE;
    }
    return JNI_TRUE;
}

extern "C" JNIEXPORT void JNICALL
Java_com_onememu_app_core_OnememuNative_nativeStopGame(JNIEnv * /*env*/,
                                                       jobject /*thiz*/) {
    std::lock_guard<std::mutex> lock(g_state_mutex);
    g_running.store(false);
    if (g_thread.joinable()) g_thread.join();
    cancel_pending_core_commands();
    invalidate_present_state();
}

extern "C" JNIEXPORT void JNICALL
Java_com_onememu_app_core_OnememuNative_nativeFrameReleased(JNIEnv * /*env*/,
                                                           jobject /*thiz*/,
                                                           jlong frame_id) {
    std::lock_guard<std::mutex> lock(g_present_mutex);
    if (g_present_frame_id == static_cast<uint64_t>(frame_id)) {
        g_present_busy = false;
    }
}

extern "C" JNIEXPORT void JNICALL
Java_com_onememu_app_core_OnememuNative_nativeSetPaused(JNIEnv * /*env*/,
                                                        jobject /*thiz*/,
                                                        jboolean paused) {
    g_paused.store(paused == JNI_TRUE);
}

extern "C" JNIEXPORT void JNICALL
Java_com_onememu_app_core_OnememuNative_nativeSetFastForward(JNIEnv * /*env*/,
                                                             jobject /*thiz*/,
                                                             jboolean enabled) {
    g_fast_forward.store(enabled == JNI_TRUE);
}

extern "C" JNIEXPORT void JNICALL
Java_com_onememu_app_core_OnememuNative_nativeSetFrameSkip(JNIEnv * /*env*/,
                                                           jobject /*thiz*/,
                                                           jint skip) {
    g_frame_skip.store(skip < 0 ? 0 : skip);
}

extern "C" JNIEXPORT void JNICALL
Java_com_onememu_app_core_OnememuNative_nativeReset(JNIEnv * /*env*/,
                                                    jobject /*thiz*/) {
    std::lock_guard<std::mutex> lock(g_state_mutex);
    if (!g_loaded || !fn_reset) return;
    run_core_command(std::make_shared<CoreCommand>(CoreCommandType::Reset));
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_onememu_app_core_OnememuNative_nativeCheatReset(JNIEnv * /*env*/,
                                                         jobject /*thiz*/) {
    std::lock_guard<std::mutex> lock(g_state_mutex);
    if (!g_loaded || !fn_cheat_reset) return JNI_FALSE;
    return run_core_command(std::make_shared<CoreCommand>(CoreCommandType::CheatReset))
               ? JNI_TRUE
               : JNI_FALSE;
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_onememu_app_core_OnememuNative_nativeCheatSet(JNIEnv *env,
                                                       jobject /*thiz*/,
                                                       jint index,
                                                       jboolean enabled,
                                                       jstring code) {
    std::lock_guard<std::mutex> lock(g_state_mutex);
    if (!g_loaded || !fn_cheat_set || !code || index < 0) return JNI_FALSE;
    auto command = std::make_shared<CoreCommand>(CoreCommandType::CheatSet);
    command->cheatIndex = static_cast<unsigned>(index);
    command->cheatEnabled = enabled == JNI_TRUE;
    command->cheatCode = jstring_to_std(env, code);
    return run_core_command(command) ? JNI_TRUE : JNI_FALSE;
}

extern "C" JNIEXPORT void JNICALL
Java_com_onememu_app_core_OnememuNative_nativeSetJoypad(JNIEnv * /*env*/,
                                                        jobject /*thiz*/,
                                                        jint port, jint mask) {
    if (port < 0 || port >= kMaxPorts) return;
    g_joypad[port].store(static_cast<uint32_t>(mask), std::memory_order_relaxed);
}

extern "C" JNIEXPORT void JNICALL
Java_com_onememu_app_core_OnememuNative_nativeSetCrashReportPath(
    JNIEnv *env, jobject /*thiz*/, jstring path) {
    g_crash_report_path = jstring_to_std(env, path);
    install_crash_handler();
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_onememu_app_core_OnememuNative_nativeLastError(JNIEnv *env,
                                                        jobject /*thiz*/) {
    if (g_last_error.empty()) return nullptr;
    return env->NewStringUTF(g_last_error.c_str());
}

extern "C" JNIEXPORT jbyteArray JNICALL
Java_com_onememu_app_core_OnememuNative_nativeSerializeState(JNIEnv *env,
                                                             jobject /*thiz*/) {
    std::lock_guard<std::mutex> lock(g_state_mutex);
    if (!g_loaded || !fn_serialize_size || !fn_serialize) return nullptr;

    auto command = std::make_shared<CoreCommand>(CoreCommandType::Serialize);
    if (!run_core_command(command) || command->output.empty()) return nullptr;

    const size_t size = command->output.size();
    jbyteArray result = env->NewByteArray(static_cast<jsize>(size));
    if (result) {
        env->SetByteArrayRegion(result, 0, static_cast<jsize>(size),
                                reinterpret_cast<const jbyte *>(command->output.data()));
    }
    return result;
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_onememu_app_core_OnememuNative_nativeUnserializeState(JNIEnv *env,
                                                               jobject /*thiz*/,
                                                               jbyteArray data) {
    std::lock_guard<std::mutex> lock(g_state_mutex);
    if (!g_loaded || !fn_unserialize || !data) return JNI_FALSE;

    const jsize len = env->GetArrayLength(data);
    if (len <= 0) return JNI_FALSE;
    auto command = std::make_shared<CoreCommand>(CoreCommandType::Unserialize);
    command->input.resize(static_cast<size_t>(len));
    env->GetByteArrayRegion(data, 0, len, reinterpret_cast<jbyte *>(command->input.data()));
    if (env->ExceptionCheck()) {
        clear_exception(env);
        return JNI_FALSE;
    }
    return run_core_command(command) ? JNI_TRUE : JNI_FALSE;
}

extern "C" JNIEXPORT jbyteArray JNICALL
Java_com_onememu_app_core_OnememuNative_nativeSaveSram(JNIEnv *env,
                                                       jobject /*thiz*/) {
    std::lock_guard<std::mutex> lock(g_state_mutex);
    if (!g_loaded || !fn_get_memory_data || !fn_get_memory_size) return nullptr;

    auto command = std::make_shared<CoreCommand>(CoreCommandType::SaveSram);
    if (!run_core_command(command) || command->output.empty()) return nullptr;

    const size_t size = command->output.size();
    jbyteArray result = env->NewByteArray(static_cast<jsize>(size));
    if (result) {
        env->SetByteArrayRegion(result, 0, static_cast<jsize>(size),
                                reinterpret_cast<const jbyte *>(command->output.data()));
    }
    return result;
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_onememu_app_core_OnememuNative_nativeLoadSram(JNIEnv *env,
                                                       jobject /*thiz*/,
                                                       jbyteArray data) {
    std::lock_guard<std::mutex> lock(g_state_mutex);
    if (!g_loaded || !fn_get_memory_data || !fn_get_memory_size || !data) return JNI_FALSE;

    const jsize len = env->GetArrayLength(data);
    if (len <= 0) return JNI_FALSE;
    auto command = std::make_shared<CoreCommand>(CoreCommandType::LoadSram);
    command->input.resize(static_cast<size_t>(len));
    env->GetByteArrayRegion(data, 0, len, reinterpret_cast<jbyte *>(command->input.data()));
    if (env->ExceptionCheck()) {
        clear_exception(env);
        return JNI_FALSE;
    }
    return run_core_command(command) ? JNI_TRUE : JNI_FALSE;
}
