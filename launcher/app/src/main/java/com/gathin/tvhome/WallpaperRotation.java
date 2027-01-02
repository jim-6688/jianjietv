package com.gathin.tvhome;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Random;

final class WallpaperRotation {
    /** Playback orders persisted in config.json (wallpaper_order). */
    static final String ORDER_SEQUENTIAL = "sequential";
    static final String ORDER_SHUFFLE = "shuffle";

    static boolean validOrder(String order) {
        return ORDER_SEQUENTIAL.equals(order) || ORDER_SHUFFLE.equals(order);
    }

    static List<File> images(File directory) {
        List<File> result = new ArrayList<>();
        File[] entries = directory == null ? null : directory.listFiles();
        if (entries == null) return result;
        Arrays.sort(entries, Comparator.comparing(File::getName));
        for (File entry : entries) {
            String name = entry.getName().toLowerCase(Locale.ROOT);
            if (entry.isFile() && entry.length() > 0 && entry.length() <= 10 * 1024 * 1024
                    && (name.endsWith(".jpg") || name.endsWith(".jpeg")
                    || name.endsWith(".png") || name.endsWith(".webp"))) {
                result.add(entry);
                if (result.size() == 100) break;
            }
        }
        return result;
    }

    static File find(List<File> images, String name) {
        for (File image : images) if (image.getName().equals(name)) return image;
        return null;
    }

    /** The on-TV choice (Launcher settings, Wallpaper) that turns the wallpaper off. */
    static final String CHOICE_NONE = "none";

    /**
     * What an on-TV wallpaper choice puts on Home in place of the theme's rotation: null when the theme decides
     * (no choice, or a picture that is no longer there), an empty list for {@link #CHOICE_NONE}, or the one picture
     * chosen from the theme's collection or its single {@code single} wallpaper.
     */
    static List<File> chosen(List<File> collection, File single, String choice) {
        if (choice == null) return null;
        if (CHOICE_NONE.equals(choice)) return Collections.emptyList();
        File picked = find(collection, choice);
        if (picked == null && single != null && choice.equals(single.getName())) picked = single;
        return picked == null ? null : Collections.singletonList(picked);
    }

    static File pick(List<File> images, String previous, Random random) {
        List<File> candidates = new ArrayList<>(images);
        if (candidates.size() > 1) candidates.removeIf(image -> image.getName().equals(previous));
        return candidates.isEmpty() ? null : candidates.get(random.nextInt(candidates.size()));
    }

    /**
     * The next picture in the sorted collection, wrapping to the first at the end. The list from
     * {@link #images(File)} is sorted by filename, so this is a stable order across restarts. A
     * previous name that is no longer in the collection starts again at the first picture.
     */
    static File next(List<File> images, String previous) {
        if (images.isEmpty()) return null;
        for (int i = 0; i < images.size(); i++) {
            if (images.get(i).getName().equals(previous)) {
                return images.get((i + 1) % images.size());
            }
        }
        return images.get(0);
    }

    /** Picks the next picture for {@code order}; an unknown order keeps the historical shuffle. */
    static File pick(List<File> images, String previous, String order, Random random) {
        return ORDER_SEQUENTIAL.equals(order)
                ? next(images, previous) : pick(images, previous, random);
    }

    /** Shuffle that avoids recently shown pictures, so a short collection does not repeat back-to-back. */
    static File pick(List<File> images, String previous, List<String> recent, String order, Random random) {
        if (ORDER_SEQUENTIAL.equals(order)) return next(images, previous);
        List<File> candidates = new ArrayList<>(images);
        if (candidates.size() > 1 && recent != null && !recent.isEmpty()) {
            List<File> fresh = new ArrayList<>();
            for (File f : candidates) if (!recent.contains(f.getName())) fresh.add(f);
            if (!fresh.isEmpty()) candidates = fresh;
        }
        return pick(candidates, previous, random);
    }

    /**
     * Absolute wall-clock deadline of the picture/clip shown at {@code changed}.
     * Scheduling against this instant (instead of counting Handler ticks) keeps the rotation accurate
     * even when a tick is delayed, the TV sleeps, or Home is covered by another app.
     */
    static long nextDue(long changed, long interval) {
        if (interval <= 0) return 0L;
        long base = changed > 0 ? changed : System.currentTimeMillis();
        return base + interval;
    }

    static boolean due(long previous, long now, long interval) {
        // Only tolerate Handler dispatch jitter (up to 1 s), never a whole minute of drift.
        long slack = Math.min(1_000L, interval / 20);
        return interval > 0 && (previous <= 0 || now < previous || now - previous >= interval - slack);
    }
}
