package com.gathin.tvhome;

import android.content.Context;

import java.io.File;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Family album wallpaper source: photos favourited on the TV or uploaded from the phone (both land in
 * favorites/) plus the local wallpapers/ collection, most recent first, without duplicates. Off by
 * default; when enabled in settings it feeds the normal static wallpaper rotation.
 */
final class FamilyAlbum {

    private FamilyAlbum() { }

    static List<File> files(Context context) {
        List<File> out = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        File favourites = WallpaperFavorites.dir(context);
        if (favourites != null) add(WallpaperRotation.images(favourites), out, seen);
        File dir = Config.dir(context);
        if (dir != null) add(WallpaperRotation.images(new File(dir, "wallpapers")), out, seen);
        out.sort((a, b) -> Long.compare(b.lastModified(), a.lastModified()));
        return out;
    }

    private static void add(List<File> source, List<File> out, Set<String> seen) {
        if (source == null) return;
        for (File f : source) {
            if (f != null && f.isFile() && seen.add(f.getName())) out.add(f);
        }
    }
}
