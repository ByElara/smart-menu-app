package com.menuapp.android.menu;


import java.io.*;


final class JvmPhotos {
    // Android's compile classpath omits java.desktop. The local JVM has ImageIO.
    static boolean decode(byte[] bytes) throws Exception {
        return Class.forName("javax.imageio.ImageIO").getMethod("read", InputStream.class)
            .invoke(null, new ByteArrayInputStream(bytes)) != null;
    }

    static byte[] photo(String id) throws Exception {
        Class<?> type = Class.forName("java.awt.image.BufferedImage");
        Object image = type.getConstructor(int.class, int.class, int.class).newInstance(12, 10, 1);
        type.getMethod("setRGB", int.class, int.class, int.class).invoke(image, 3, 4, id.hashCode());
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        Class.forName("javax.imageio.ImageIO").getMethod("write", Class.forName("java.awt.image.RenderedImage"),
            String.class, OutputStream.class).invoke(null, image, id.equals("meal") ? "jpg" : "png", out);
        return out.toByteArray();
    }
}
