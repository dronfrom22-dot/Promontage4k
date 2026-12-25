package com.promontage4k;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.media.MediaMetadataRetriever;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;

import androidx.media3.common.MediaItem;
import androidx.media3.common.MimeTypes;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.effect.Presentation;
import androidx.media3.transformer.Composition;
import androidx.media3.transformer.EditedMediaItem;
import androidx.media3.transformer.EditedMediaItemSequence;
import androidx.media3.transformer.Effects;
import androidx.media3.transformer.ExportException;
import androidx.media3.transformer.ExportResult;
import androidx.media3.transformer.Transformer;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Full-project 4K MP4 renderer. Clips are placed at song-relative positions where available.
 * Gaps become black frames; audio sequences are mixed from time zero.
 */
@UnstableApi
public final class MontageExportEngine {
    public interface Callback {
        void onCompleted();
        void onError(String message);
    }

    private MontageExportEngine() {}

    public static void export(Context context, List<Uri> videoUris,
                              List<Long> trimInMs, List<Long> trimOutMs,
                              List<Long> clipStartMs, List<Uri> audioUris,
                              Uri destination, Callback callback) throws Exception {
        if (videoUris == null || videoUris.isEmpty())
            throw new IllegalArgumentException("Додайте хоча б один відеокліп");
        if (trimInMs == null || trimOutMs == null || clipStartMs == null ||
                trimInMs.size() != videoUris.size() || trimOutMs.size() != videoUris.size() ||
                clipStartMs.size() != videoUris.size())
            throw new IllegalArgumentException("Некоректні дані таймлайна");

        File blackFrame = createBlackFrame(context);
        EditedMediaItemSequence.Builder videoSequence =
                new EditedMediaItemSequence.Builder(new ArrayList<>());
        long timelineCursorMs = 0;

        for (int i = 0; i < videoUris.size(); i++) {
            long sourceDurationMs = getDurationMs(context, videoUris.get(i));
            long sourceInMs = Math.max(0L, trimInMs.get(i));
            long sourceOutMs = trimOutMs.get(i) == null || trimOutMs.get(i) < 0
                    ? sourceDurationMs : Math.min(trimOutMs.get(i), sourceDurationMs);
            if (sourceOutMs <= sourceInMs)
                throw new IllegalArgumentException("Некоректний IN/OUT у кліпі " + (i + 1));

            long desiredStartMs = clipStartMs.get(i) == null ? -1L : clipStartMs.get(i);
            long actualStartMs = desiredStartMs >= 0 ? desiredStartMs : timelineCursorMs;
            // A single video lane cannot show overlapping clips. Keep order and avoid overlap.
            if (actualStartMs < timelineCursorMs) actualStartMs = timelineCursorMs;

            long gapMs = actualStartMs - timelineCursorMs;
            if (gapMs > 0) {
                MediaItem blackItem = new MediaItem.Builder()
                        .setUri(Uri.fromFile(blackFrame))
                        .setImageDurationMs(gapMs)
                        .build();
                Effects blackEffects = new Effects(Collections.emptyList(),
                        Collections.singletonList(Presentation.createForWidthAndHeight(
                                3840, 2160, Presentation.LAYOUT_SCALE_TO_FIT)));
                videoSequence.addItem(new EditedMediaItem.Builder(blackItem)
                        .setFrameRate(30).setEffects(blackEffects).build());
            }

            MediaItem media = new MediaItem.Builder()
                    .setUri(videoUris.get(i))
                    .setClippingConfiguration(new MediaItem.ClippingConfiguration.Builder()
                            .setStartPositionMs(sourceInMs)
                            .setEndPositionMs(sourceOutMs)
                            .build())
                    .build();
            Effects videoEffects = new Effects(Collections.emptyList(),
                    Collections.singletonList(Presentation.createForWidthAndHeight(
                            3840, 2160, Presentation.LAYOUT_SCALE_TO_FIT)));
            videoSequence.addItem(new EditedMediaItem.Builder(media).setFrameRate(30).setEffects(videoEffects).build());
            timelineCursorMs = actualStartMs + (sourceOutMs - sourceInMs);
        }

        ArrayList<EditedMediaItemSequence> sequences = new ArrayList<>();
        sequences.add(videoSequence.build());
        if (audioUris != null) {
            for (Uri audio : audioUris) {
                if (audio == null) continue;
                EditedMediaItem item = new EditedMediaItem.Builder(MediaItem.fromUri(audio))
                        .setRemoveVideo(true).build();
                sequences.add(new EditedMediaItemSequence.Builder(Collections.singletonList(item))
                        .setIsLooping(true).build());
            }
        }

        File output = File.createTempFile("promontage-render-", ".mp4", context.getCacheDir());
        Composition composition = new Composition.Builder(sequences)
                .experimentalSetForceAudioTrack(true).build();
        Transformer transformer = new Transformer.Builder(context)
                .setVideoMimeType(MimeTypes.VIDEO_H264)
                .setAudioMimeType(MimeTypes.AUDIO_AAC)
                .addListener(new Transformer.Listener() {
                    @Override public void onCompleted(Composition c, ExportResult result) {
                        new Thread(() -> {
                            try (FileInputStream in = new FileInputStream(output);
                                 OutputStream out = context.getContentResolver().openOutputStream(destination, "w")) {
                                if (out == null) throw new IllegalStateException("Не вдалося відкрити файл призначення");
                                byte[] buffer = new byte[1024 * 1024];
                                int read;
                                while ((read = in.read(buffer)) != -1) out.write(buffer, 0, read);
                                out.flush();
                                output.delete();
                                callback.onCompleted();
                            } catch (Exception e) {
                                output.delete();
                                callback.onError(message(e));
                            }
                        }, "ProMontageSave").start();
                    }
                    @Override public void onError(Composition c, ExportResult result, ExportException e) {
                        output.delete();
                        callback.onError(message(e));
                    }
                }).build();
        new Handler(Looper.getMainLooper()).post(() -> {
            try {
                transformer.start(composition, output.getAbsolutePath());
            } catch (Exception e) {
                output.delete();
                callback.onError(message(e));
            }
        });
    }

    private static File createBlackFrame(Context context) throws Exception {
        File file = new File(context.getCacheDir(), "promontage-black.png");
        if (!file.exists()) {
            Bitmap bitmap = Bitmap.createBitmap(16, 9, Bitmap.Config.ARGB_8888);
            bitmap.eraseColor(Color.BLACK);
            try (FileOutputStream stream = new FileOutputStream(file)) {
                bitmap.compress(Bitmap.CompressFormat.PNG, 100, stream);
                stream.flush();
            } finally {
                bitmap.recycle();
            }
        }
        return file;
    }

    private static long getDurationMs(Context context, Uri uri) throws Exception {
        MediaMetadataRetriever retriever = new MediaMetadataRetriever();
        try {
            retriever.setDataSource(context, uri);
            String value = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION);
            if (value == null) throw new IllegalStateException("Не вдалося визначити тривалість відео: " + uri);
            return Long.parseLong(value);
        } finally {
            retriever.release();
        }
    }

    private static String message(Exception e) {
        return e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
    }
}
