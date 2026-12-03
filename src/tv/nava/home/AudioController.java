package tv.nava.home;

import android.content.Context;
import android.media.AudioManager;

final class AudioController {
    private final AudioManager audio;

    AudioController(Context context) {
        audio = context.getSystemService(AudioManager.class);
    }

    int maxVolume() {
        if (audio == null) return 0;
        try {
            return audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC);
        } catch (SecurityException unavailable) {
            return 0;
        }
    }

    int volumePercent(int max) {
        if (audio == null || max <= 0) return 0;
        try {
            if (audio.isStreamMute(AudioManager.STREAM_MUSIC)) return 0;
            int volume = audio.getStreamVolume(AudioManager.STREAM_MUSIC);
            return LauncherRules.clamp(Math.round(100f * volume / max), 100);
        } catch (SecurityException unavailable) {
            return 0;
        }
    }

    boolean canAdjust(int max) {
        if (audio == null || max <= 0) return false;
        try {
            return !audio.isVolumeFixed();
        } catch (SecurityException unavailable) {
            return false;
        }
    }

    void setPercent(float percent, int max) {
        if (!canAdjust(max) || !Float.isFinite(percent)) return;
        int rounded = Math.round(Math.max(0, Math.min(100, percent)) * max / 100f);
        try {
            audio.setStreamVolume(AudioManager.STREAM_MUSIC, rounded, 0);
        } catch (SecurityException unavailable) {
            // Keep the displayed level when this device restricts media-volume adjustment.
        }
    }

    void adjust(int direction) {
        if (audio == null || direction == 0) return;
        try {
            audio.adjustStreamVolume(AudioManager.STREAM_MUSIC, Integer.signum(direction), 0);
        } catch (SecurityException unavailable) {
            // The launcher can keep displaying the current volume on restricted devices.
        }
    }
}
