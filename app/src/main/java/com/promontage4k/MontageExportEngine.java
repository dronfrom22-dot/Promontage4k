package com.promontage4k;

import android.content.Context;
import android.net.Uri;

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
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Full-project MP4 renderer. Video clips are concatenated in timeline order.
 * Each supplied audio URI is mixed as an independent audio sequence starting at t=0.
 * Media3 performs decode, composition, H.264/AAC encoding and muxing.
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
                              List<Uri> audioUris, Uri destination,
                              Callback callback) throws Exception {
        if (videoUris == null || videoUris.isEmpty())
            throw new IllegalArgumentException("Додайте хоча б один відеокліп");
        if (trimInMs == null || trimOutMs == null ||
                trimInMs.size() != videoUris.size() || trimOutMs.size() != videoUris.size())
            throw new IllegalArgumentException("Некоректні межі монтажу");

        ArrayList<EditedMediaItem> videoItems = new ArrayList<>();
        for (int i = 0; i < videoUris.size(); i++) {
            long start = Math.max(0L, trimInMs.get(i));
            long end = trimOutMs.get(i) == null ? C_END : trimOutMs.get(i);
            MediaItem.Builder media = new MediaItem.Builder().setUri(videoUris.get(i));
            if (end != C_END) {
                if (end <= start) throw new IllegalArgumentException("OUT має бути пізніше IN для кліпу " + (i + 1));
                media.setClippingConfiguration(new MediaItem.ClippingConfiguration.Builder()
                        .setStartPositionMs(start).setEndPositionMs(end).build());
            } else if (start > 0) {
                media.setClippingConfiguration(new MediaItem.ClippingConfiguration.Builder()
                        .setStartPositionMs(start).build());
            }
            Effects videoEffects = new Effects(Collections.emptyList(),
                    Collections.singletonList(Presentation.createForWidthAndHeight(
                            3840, 2160, Presentation.LAYOUT_SCALE_TO_FIT)));
            videoItems.add(new EditedMediaItem.Builder(media.build()).setEffects(videoEffects).build());
        }

        ArrayList<EditedMediaItemSequence> sequences = new ArrayList<>();
        sequences.add(new EditedMediaItemSequence.Builder(videoItems)
                .experimentalSetForceAudioTrack(true)
                .experimentalSetForceVideoTrack(true)
                .build());

        if (audioUris != null) {
            for (Uri audio : audioUris) {
                if (audio == null) continue;
                EditedMediaItem item = new EditedMediaItem.Builder(MediaItem.fromUri(audio))
                        .setRemoveVideo(true).build();
                sequences.add(new EditedMediaItemSequence.Builder(Collections.singletonList(item))
                        .experimentalSetForceAudioTrack(true)
                        .experimentalSetForceVideoTrack(false)
                        .setIsLooping(true)
                        .build());
            }
        }

        File output = File.createTempFile("promontage-render-", ".mp4", context.getCacheDir());
        Composition composition = new Composition.Builder(sequences).build();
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
        transformer.start(composition, output.getAbsolutePath());
    }

    private static final long C_END = Long.MAX_VALUE;
    private static String message(Exception e) {
        return e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
    }
}
