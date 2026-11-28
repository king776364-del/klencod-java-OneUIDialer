package com.example.oneuidialer;

import android.content.Context;
import android.media.MediaRecorder;
import android.os.Build;

import java.io.File;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * تسجيل المكالمة عبر الميكروفون. أندرويد 10+ يمنع التطبيقات العادية من التقاط
 * صوت الطرف الآخر مباشرة، لذلك يُسجَّل صوتك، ويُسجَّل الطرفان عند تشغيل السماعة.
 */
final class CallRecorder {

    private static MediaRecorder recorder;
    private static File currentFile;

    private CallRecorder() {
    }

    static File dir(Context ctx) {
        File base = ctx.getExternalFilesDir(null);
        if (base == null) base = ctx.getFilesDir();
        File d = new File(base, "recordings");
        if (!d.exists()) d.mkdirs();
        return d;
    }

    static boolean isRecording() {
        return recorder != null;
    }

    static File start(Context ctx, String number) {
        if (recorder != null) return currentFile;
        try {
            String stamp = new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(new Date());
            String digits = Util.digitsOnly(number);
            if (digits.length() == 0) digits = "unknown";
            File f = new File(dir(ctx), "call_" + stamp + "_" + digits + ".m4a");

            MediaRecorder mr = Build.VERSION.SDK_INT >= 31
                    ? new MediaRecorder(ctx) : new MediaRecorder();
            try {
                mr.setAudioSource(MediaRecorder.AudioSource.MIC);
                mr.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4);
                mr.setAudioEncoder(MediaRecorder.AudioEncoder.AAC);
                mr.setAudioEncodingBitRate(96000);
                mr.setAudioSamplingRate(44100);
                mr.setOutputFile(f.getAbsolutePath());
                mr.prepare();
                mr.start();
            } catch (Exception e) {
                try {
                    mr.release();
                } catch (Exception ignored) {
                }
                f.delete();
                return null;
            }
            recorder = mr;
            currentFile = f;
            return f;
        } catch (Exception e) {
            recorder = null;
            currentFile = null;
            return null;
        }
    }

    static void stop() {
        MediaRecorder mr = recorder;
        File f = currentFile;
        recorder = null;
        currentFile = null;
        if (mr == null) return;
        try {
            mr.stop();
        } catch (Exception e) {
            // تسجيل قصير جداً: نحذف الملف الفارغ
            if (f != null) f.delete();
        }
        try {
            mr.release();
        } catch (Exception ignored) {
        }
    }
}
