package com.yagay.YFloat;

import android.content.ClipData;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.net.Uri;
import java.io.File;
import java.io.FileOutputStream;

/** Explicit image target launch, using an isolated read-granted cache URI. */
final class ImageShareUtils {
    static boolean openExplicit(Context context, Bitmap image, String pkg, String cls, boolean viewMode) {
        if (context == null || image == null || image.isRecycled() || pkg == null || pkg.isBlank() || cls == null || cls.isBlank()) return false;
        Context app = context.getApplicationContext();
        try {
            File dir = new File(app.getCacheDir(), "shared_images");
            if (!dir.isDirectory() && !dir.mkdirs()) throw new IllegalStateException("Image cache unavailable");
            File[] old = dir.listFiles();
            if (old != null) for (File f : old) if (f.isFile() && f.lastModified() < System.currentTimeMillis()-86400000L) f.delete();
            File file = new File(dir, "YFloat_" + System.currentTimeMillis() + ".png");
            try (FileOutputStream out = new FileOutputStream(file)) {
                if (!image.compress(Bitmap.CompressFormat.PNG, 100, out)) throw new IllegalStateException("PNG encode failed");
            }
            Uri uri = ImageShareProvider.uriFor(app, file);
            Intent intent = new Intent(viewMode ? Intent.ACTION_VIEW : Intent.ACTION_SEND);
            if (viewMode) intent.setDataAndType(uri, "image/png");
            else intent.setType("image/png").putExtra(Intent.EXTRA_STREAM, uri);
            intent.setClipData(ClipData.newRawUri("YFloat image", uri));
            intent.setClassName(pkg, cls);
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_GRANT_READ_URI_PERMISSION);
            app.startActivity(intent);
            return true;
        } catch (Exception e) {
            com.yagay.common.sdk.YCommonAndroid.get().log(5, "YFloat explicit image launch failed", e);
            return false;
        }
    }
    private ImageShareUtils() {}
}
