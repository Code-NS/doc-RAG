package com.rag.platform.util;

import lombok.extern.slf4j.Slf4j;

import java.awt.AlphaComposite;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.awt.image.ConvolveOp;
import java.awt.image.Kernel;

/**
 * OCR pre-processing pipeline: convert to grayscale, denoise via box-blur, binarize via Otsu's
 * method, and optionally upscale low-DPI scans for better Tesseract accuracy.
 *
 * All operations operate on {@link BufferedImage} and are synchronous + CPU-bound.
 */
@Slf4j
public final class ImagePreprocessor {

    private ImagePreprocessor() {}

    public static BufferedImage preprocess(BufferedImage src) {
        if (src == null) return null;
        BufferedImage gray = toGrayscale(src);
        BufferedImage denoised = denoise(gray);
        BufferedImage upscaled = denoised.getWidth() < 1500 ? upscale(denoised, 2.0) : denoised;
        return binarize(upscaled);
    }

    public static BufferedImage toGrayscale(BufferedImage src) {
        BufferedImage out = new BufferedImage(src.getWidth(), src.getHeight(), BufferedImage.TYPE_BYTE_GRAY);
        Graphics2D g = out.createGraphics();
        g.setComposite(AlphaComposite.Src);
        g.drawImage(src, 0, 0, null);
        g.dispose();
        return out;
    }

    public static BufferedImage denoise(BufferedImage src) {
        float[] kernel = {
                1f / 9f, 1f / 9f, 1f / 9f,
                1f / 9f, 1f / 9f, 1f / 9f,
                1f / 9f, 1f / 9f, 1f / 9f
        };
        ConvolveOp op = new ConvolveOp(new Kernel(3, 3, kernel), ConvolveOp.EDGE_NO_OP, null);
        return op.filter(src, null);
    }

    public static BufferedImage upscale(BufferedImage src, double factor) {
        int w = (int) Math.round(src.getWidth() * factor);
        int h = (int) Math.round(src.getHeight() * factor);
        BufferedImage out = new BufferedImage(w, h, src.getType() == 0 ? BufferedImage.TYPE_INT_RGB : src.getType());
        Graphics2D g = out.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
        g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
        g.drawImage(src, 0, 0, w, h, null);
        g.dispose();
        return out;
    }

    /**
     * Otsu's threshold: maximize between-class variance of pixel intensities.
     */
    public static BufferedImage binarize(BufferedImage src) {
        BufferedImage gray = src.getType() == BufferedImage.TYPE_BYTE_GRAY ? src : toGrayscale(src);
        int[] hist = histogram(gray);
        int total = gray.getWidth() * gray.getHeight();
        float sum = 0;
        for (int t = 0; t < 256; t++) sum += t * hist[t];
        float sumB = 0;
        int wB = 0;
        float varMax = 0;
        int threshold = 127;
        for (int t = 0; t < 256; t++) {
            wB += hist[t];
            if (wB == 0) continue;
            int wF = total - wB;
            if (wF == 0) break;
            sumB += t * hist[t];
            float mB = sumB / wB;
            float mF = (sum - sumB) / wF;
            float varBetween = (float) wB * wF * (mB - mF) * (mB - mF);
            if (varBetween > varMax) {
                varMax = varBetween;
                threshold = t;
            }
        }
        BufferedImage out = new BufferedImage(gray.getWidth(), gray.getHeight(), BufferedImage.TYPE_BYTE_BINARY);
        for (int y = 0; y < gray.getHeight(); y++) {
            for (int x = 0; x < gray.getWidth(); x++) {
                int v = gray.getRaster().getSample(x, y, 0);
                out.getRaster().setSample(x, y, 0, v > threshold ? 1 : 0);
            }
        }
        return out;
    }

    private static int[] histogram(BufferedImage gray) {
        int[] h = new int[256];
        for (int y = 0; y < gray.getHeight(); y++) {
            for (int x = 0; x < gray.getWidth(); x++) {
                int v = gray.getRaster().getSample(x, y, 0);
                if (v >= 0 && v < 256) h[v]++;
            }
        }
        return h;
    }
}
