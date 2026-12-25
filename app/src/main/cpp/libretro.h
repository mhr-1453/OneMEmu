#ifndef ONEMEMU_LIBRETRO_H
#define ONEMEMU_LIBRETRO_H

/*
 * Minimal subset of the libretro API header, bundled so the frontend builds
 * without network access. scripts/fetch-cores.sh + the CI workflow replace
 * this file with the canonical header from libretro/RetroArch before
 * compiling. The subset below covers everything OneMEmu's frontend uses;
 * struct layouts and enum values match the official libretro.h ABI.
 *
 * NOTE: an earlier revision of this bundled header shipped WRONG environment
 * command IDs (SHUTDOWN 19->7, SET_PERFORMANCE_LEVEL 25->8, SET_INPUT_DESCRIPTORS
 * 30->11, SET_SUPPORT_NO_GAME 24->18, SET_GEOMETRY 33->37, GET_INPUT_BITMASKS
 * 51->51|EXPERIMENTAL), which made the frontend misinterpret core requests.
 * All values below are the canonical ones.
 */

#include <stddef.h>
#include <stdint.h>

#define RETRO_API_VERSION 1

/* --- Callback typedefs ---------------------------------------------------- */

typedef void (*retro_video_refresh_t)(const void *data, unsigned width,
                                      unsigned height, size_t pitch);
typedef void (*retro_audio_sample_t)(int16_t left, int16_t right);
typedef size_t (*retro_audio_sample_batch_t)(const int16_t *data, size_t frames);
typedef void (*retro_input_poll_t)(void);
typedef int16_t (*retro_input_state_t)(unsigned port, unsigned device,
                                       unsigned index, unsigned id);
typedef bool (*retro_environment_t)(unsigned cmd, void *data);

/* --- Enums and constants --------------------------------------------------- */

enum retro_log_level {
    RETRO_LOG_DEBUG = 0,
    RETRO_LOG_INFO,
    RETRO_LOG_WARN,
    RETRO_LOG_ERROR
};

typedef void (*retro_log_printf_t)(enum retro_log_level level, const char *fmt, ...);
struct retro_log_callback {
    retro_log_printf_t log;
};

enum retro_pixel_format {
    RETRO_PIXEL_FORMAT_0RGB1555 = 0,
    RETRO_PIXEL_FORMAT_XRGB8888 = 1,
    RETRO_PIXEL_FORMAT_RGB565   = 2,
    RETRO_PIXEL_FORMAT_UNKNOWN  = 3
};

#define RETRO_DEVICE_NONE    0
#define RETRO_DEVICE_JOYPAD  1
#define RETRO_DEVICE_ANALOG  5

#define RETRO_DEVICE_ID_JOYPAD_B      0
#define RETRO_DEVICE_ID_JOYPAD_Y      1
#define RETRO_DEVICE_ID_JOYPAD_SELECT 2
#define RETRO_DEVICE_ID_JOYPAD_START  3
#define RETRO_DEVICE_ID_JOYPAD_UP     4
#define RETRO_DEVICE_ID_JOYPAD_DOWN   5
#define RETRO_DEVICE_ID_JOYPAD_LEFT   6
#define RETRO_DEVICE_ID_JOYPAD_RIGHT  7
#define RETRO_DEVICE_ID_JOYPAD_A      8
#define RETRO_DEVICE_ID_JOYPAD_X      9
#define RETRO_DEVICE_ID_JOYPAD_L      10
#define RETRO_DEVICE_ID_JOYPAD_R      11
#define RETRO_DEVICE_ID_JOYPAD_MASK   256

#define RETRO_MEMORY_SAVE_RAM   0
#define RETRO_MEMORY_RTC        1
#define RETRO_MEMORY_SYSTEM_RAM 2

#define RETRO_ENVIRONMENT_EXPERIMENTAL 0x10000

/* Environment command IDs — values must match the canonical libretro.h. */
#define RETRO_ENVIRONMENT_GET_OVERSCAN                  2
#define RETRO_ENVIRONMENT_GET_CAN_DUPE                  3
#define RETRO_ENVIRONMENT_SET_MESSAGE                   6
#define RETRO_ENVIRONMENT_SHUTDOWN                      7
#define RETRO_ENVIRONMENT_SET_PERFORMANCE_LEVEL         8
#define RETRO_ENVIRONMENT_GET_SYSTEM_DIRECTORY          9
#define RETRO_ENVIRONMENT_SET_PIXEL_FORMAT              10
#define RETRO_ENVIRONMENT_SET_INPUT_DESCRIPTORS         11
#define RETRO_ENVIRONMENT_SET_HW_RENDER                 14
#define RETRO_ENVIRONMENT_GET_VARIABLE                  15
#define RETRO_ENVIRONMENT_SET_VARIABLES                 16
#define RETRO_ENVIRONMENT_GET_VARIABLE_UPDATE           17
#define RETRO_ENVIRONMENT_SET_SUPPORT_NO_GAME           18
#define RETRO_ENVIRONMENT_GET_LIBRETRO_PATH             19
#define RETRO_ENVIRONMENT_GET_INPUT_DEVICE_CAPABILITIES 24
#define RETRO_ENVIRONMENT_GET_LOG_INTERFACE             27
#define RETRO_ENVIRONMENT_GET_CORE_ASSETS_DIRECTORY     30
#define RETRO_ENVIRONMENT_GET_SAVE_DIRECTORY            31
#define RETRO_ENVIRONMENT_SET_SYSTEM_AV_INFO            32
#define RETRO_ENVIRONMENT_SET_PROC_ADDRESS_CALLBACK     33
#define RETRO_ENVIRONMENT_SET_GEOMETRY                  37
#define RETRO_ENVIRONMENT_GET_CURRENT_SOFTWARE_FRAMEBUFFER (40 | RETRO_ENVIRONMENT_EXPERIMENTAL)
#define RETRO_ENVIRONMENT_GET_INPUT_BITMASKS            (51 | RETRO_ENVIRONMENT_EXPERIMENTAL)

/* --- Structs --------------------------------------------------------------- */

struct retro_game_geometry {
    unsigned base_width;
    unsigned base_height;
    unsigned max_width;
    unsigned max_height;
    float aspect_ratio;
};

struct retro_system_timing {
    double fps;
    double sample_rate;
};

struct retro_system_av_info {
    struct retro_game_geometry geometry;
    struct retro_system_timing timing;
};

struct retro_variable {
    const char *key;
    const char *value;
};

struct retro_game_info {
    const char *path;
    const void *data;
    size_t size;
    const char *meta;
};

struct retro_system_info {
    const char *library_name;
    const char *library_version;
    const char *valid_extensions;
    bool need_fullpath;
    bool block_extract;
};

#endif /* ONEMEMU_LIBRETRO_H */
