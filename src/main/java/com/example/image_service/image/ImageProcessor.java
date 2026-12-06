package com.example.image_service.image;

import com.example.image_service.image.TransformRequest.Crop;
import com.example.image_service.image.TransformRequest.Filters;
import com.example.image_service.image.TransformRequest.Resize;
import com.example.image_service.image.TransformRequest.Transformations;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.AffineTransform;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.Iterator;
import java.util.Map;
import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.stream.ImageInputStream;
import org.springframework.stereotype.Component;

/**
 * Inspects and transforms raster images using standard JDK ImageIO and 2D graphics.
 */
@Component
public class ImageProcessor {

	private static final int MAX_DIMENSION = 10_000;

	private static final Map<String, String> FORMAT_ALIASES = Map.of(
			"jpg", "jpeg",
			"jpeg", "jpeg",
			"png", "png",
			"gif", "gif",
			"bmp", "bmp");

	private static final Map<String, String> FORMAT_CONTENT_TYPES = Map.of(
			"jpeg", "image/jpeg",
			"png", "image/png",
			"gif", "image/gif",
			"bmp", "image/bmp");

	public record ImageInfo(String format, String contentType, int width, int height) {
	}

	public record ProcessedImage(byte[] bytes, String format, String contentType, int width, int height) {
	}

	public ImageInfo inspect(byte[] bytes) {
		if (bytes == null || bytes.length == 0) {
			throw new IllegalArgumentException("Image payload must not be empty");
		}
		try (ImageInputStream input = ImageIO.createImageInputStream(new ByteArrayInputStream(bytes))) {
			if (input == null) {
				throw new IllegalArgumentException("Unsupported or unreadable image file");
			}
			Iterator<ImageReader> readers = ImageIO.getImageReaders(input);
			if (!readers.hasNext()) {
				throw new IllegalArgumentException("Unsupported or unreadable image format");
			}
			ImageReader reader = readers.next();
			try {
				reader.setInput(input, true, true);
				String detected = normalizeFormat(reader.getFormatName());
				int width = reader.getWidth(0);
				int height = reader.getHeight(0);
				return new ImageInfo(detected, contentTypeFor(detected), width, height);
			} finally {
				reader.dispose();
			}
		} catch (IOException ex) {
			throw new IllegalArgumentException("Failed to read image file", ex);
		}
	}

	public ProcessedImage transform(byte[] sourceBytes, String sourceFormat, TransformRequest request) {
		if (request == null) {
			throw new IllegalArgumentException("Transform request must not be null");
		}
		Transformations ops = request.resolvedTransformations();
		BufferedImage current = readBufferedImage(sourceBytes);

		if (ops.crop() != null) {
			current = applyCrop(current, ops.crop());
		}
		if (ops.resize() != null) {
			current = applyResize(current, ops.resize());
		}
		if (ops.rotate() != null && ops.rotate() % 360 != 0) {
			current = applyRotate(current, ops.rotate());
		}
		if (Boolean.TRUE.equals(ops.mirror())) {
			current = applyFlip(current, true, false);
		}
		if (Boolean.TRUE.equals(ops.flip())) {
			current = applyFlip(current, false, true);
		}
		if (ops.filters() != null) {
			current = applyFilters(current, ops.filters());
		}

		String targetFormat = (ops.format() != null && !ops.format().isBlank())
				? normalizeFormat(ops.format())
				: normalizeFormat(sourceFormat);

		byte[] outputBytes = encode(current, targetFormat);
		return new ProcessedImage(
				outputBytes,
				targetFormat,
				contentTypeFor(targetFormat),
				current.getWidth(),
				current.getHeight());
	}

	private BufferedImage readBufferedImage(byte[] bytes) {
		try {
			BufferedImage image = ImageIO.read(new ByteArrayInputStream(bytes));
			if (image == null) {
				throw new IllegalArgumentException("Unsupported or unreadable image file");
			}
			return image;
		} catch (IOException ex) {
			throw new IllegalArgumentException("Failed to decode image", ex);
		}
	}

	private BufferedImage applyCrop(BufferedImage source, Crop crop) {
		int x = crop.x() != null ? crop.x() : 0;
		int y = crop.y() != null ? crop.y() : 0;
		Integer w = crop.width();
		Integer h = crop.height();
		if (w == null || h == null || w <= 0 || h <= 0) {
			throw new IllegalArgumentException("Crop width and height must be positive");
		}
		if (x < 0 || y < 0 || x + w > source.getWidth() || y + h > source.getHeight()) {
			throw new IllegalArgumentException(
					"Crop rectangle exceeds image bounds (" + source.getWidth() + "x" + source.getHeight() + ")");
		}
		BufferedImage sub = source.getSubimage(x, y, w, h);
		return copyImage(sub, imageTypeFor(source));
	}

	private BufferedImage applyResize(BufferedImage source, Resize resize) {
		Integer reqW = resize.width();
		Integer reqH = resize.height();
		if ((reqW == null || reqW <= 0) && (reqH == null || reqH <= 0)) {
			throw new IllegalArgumentException("Resize requires positive width and/or height");
		}

		int targetW;
		int targetH;
		boolean keepAspect = Boolean.TRUE.equals(resize.keepAspectRatio());

		if (reqW != null && reqW > 0 && (reqH == null || reqH <= 0)) {
			targetW = reqW;
			targetH = Math.max(1, (int) Math.round((double) source.getHeight() * reqW / source.getWidth()));
		} else if (reqH != null && reqH > 0 && (reqW == null || reqW <= 0)) {
			targetH = reqH;
			targetW = Math.max(1, (int) Math.round((double) source.getWidth() * reqH / source.getHeight()));
		} else if (keepAspect) {
			double scale = Math.min((double) reqW / source.getWidth(), (double) reqH / source.getHeight());
			targetW = Math.max(1, (int) Math.round(source.getWidth() * scale));
			targetH = Math.max(1, (int) Math.round(source.getHeight() * scale));
		} else {
			targetW = reqW;
			targetH = reqH;
		}

		if (targetW > MAX_DIMENSION || targetH > MAX_DIMENSION) {
			throw new IllegalArgumentException("Target dimensions exceed maximum allowed size of " + MAX_DIMENSION);
		}

		BufferedImage resized = new BufferedImage(targetW, targetH, imageTypeFor(source));
		Graphics2D g = resized.createGraphics();
		try {
			configureQuality(g);
			g.drawImage(source, 0, 0, targetW, targetH, null);
		} finally {
			g.dispose();
		}
		return resized;
	}

	private BufferedImage applyRotate(BufferedImage source, int degrees) {
		double radians = Math.toRadians(degrees);
		double sin = Math.abs(Math.sin(radians));
		double cos = Math.abs(Math.cos(radians));
		int srcW = source.getWidth();
		int srcH = source.getHeight();
		int newW = Math.max(1, (int) Math.round(srcW * cos + srcH * sin));
		int newH = Math.max(1, (int) Math.round(srcH * cos + srcW * sin));

		BufferedImage rotated = new BufferedImage(newW, newH, imageTypeFor(source));
		Graphics2D g = rotated.createGraphics();
		try {
			configureQuality(g);
			AffineTransform transform = new AffineTransform();
			transform.translate((newW - srcW) / 2.0, (newH - srcH) / 2.0);
			transform.rotate(radians, srcW / 2.0, srcH / 2.0);
			g.drawRenderedImage(source, transform);
		} finally {
			g.dispose();
		}
		return rotated;
	}

	private BufferedImage applyFlip(BufferedImage source, boolean horizontal, boolean vertical) {
		int w = source.getWidth();
		int h = source.getHeight();
		BufferedImage flipped = new BufferedImage(w, h, imageTypeFor(source));
		Graphics2D g = flipped.createGraphics();
		try {
			int sx = horizontal ? -1 : 1;
			int sy = vertical ? -1 : 1;
			int tx = horizontal ? w : 0;
			int ty = vertical ? h : 0;
			AffineTransform transform = AffineTransform.getTranslateInstance(tx, ty);
			transform.scale(sx, sy);
			g.drawRenderedImage(source, transform);
		} finally {
			g.dispose();
		}
		return flipped;
	}

	private BufferedImage applyFilters(BufferedImage source, Filters filters) {
		boolean grayscale = Boolean.TRUE.equals(filters.grayscale());
		boolean sepia = Boolean.TRUE.equals(filters.sepia());
		if (!grayscale && !sepia) {
			return source;
		}

		int w = source.getWidth();
		int h = source.getHeight();
		BufferedImage out = copyImage(source, imageTypeFor(source));

		for (int y = 0; y < h; y++) {
			for (int x = 0; x < w; x++) {
				int argb = out.getRGB(x, y);
				int a = (argb >> 24) & 0xff;
				int r = (argb >> 16) & 0xff;
				int g = (argb >> 8) & 0xff;
				int b = argb & 0xff;

				if (sepia) {
					int tr = Math.min(255, (int) Math.round(0.393 * r + 0.769 * g + 0.189 * b));
					int tg = Math.min(255, (int) Math.round(0.349 * r + 0.686 * g + 0.168 * b));
					int tb = Math.min(255, (int) Math.round(0.272 * r + 0.534 * g + 0.131 * b));
					r = tr;
					g = tg;
					b = tb;
				}
				if (grayscale) {
					int gray = (int) Math.round(0.299 * r + 0.587 * g + 0.114 * b);
					r = gray;
					g = gray;
					b = gray;
				}

				out.setRGB(x, y, (a << 24) | (r << 16) | (g << 8) | b);
			}
		}
		return out;
	}

	private byte[] encode(BufferedImage image, String format) {
		BufferedImage toWrite = image;
		if (("jpeg".equals(format) || "bmp".equals(format)) && image.getColorModel().hasAlpha()) {
			toWrite = flattenAlpha(image);
		}
		ByteArrayOutputStream out = new ByteArrayOutputStream();
		try {
			boolean written = ImageIO.write(toWrite, format, out);
			if (!written) {
				throw new IllegalArgumentException("Unsupported output image format: " + format);
			}
			return out.toByteArray();
		} catch (IOException ex) {
			throw new UncheckedIOException("Failed to encode image as " + format, ex);
		}
	}

	private BufferedImage flattenAlpha(BufferedImage source) {
		BufferedImage rgb = new BufferedImage(source.getWidth(), source.getHeight(), BufferedImage.TYPE_INT_RGB);
		Graphics2D g = rgb.createGraphics();
		try {
			g.setColor(Color.WHITE);
			g.fillRect(0, 0, source.getWidth(), source.getHeight());
			g.drawImage(source, 0, 0, null);
		} finally {
			g.dispose();
		}
		return rgb;
	}

	private BufferedImage copyImage(BufferedImage source, int type) {
		BufferedImage copy = new BufferedImage(source.getWidth(), source.getHeight(), type);
		Graphics2D g = copy.createGraphics();
		try {
			g.drawImage(source, 0, 0, null);
		} finally {
			g.dispose();
		}
		return copy;
	}

	private int imageTypeFor(BufferedImage source) {
		return source.getColorModel().hasAlpha() ? BufferedImage.TYPE_INT_ARGB : BufferedImage.TYPE_INT_RGB;
	}

	private void configureQuality(Graphics2D g) {
		g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
		g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
		g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
	}

	public String normalizeFormat(String format) {
		if (format == null || format.isBlank()) {
			throw new IllegalArgumentException("Image format must not be blank");
		}
		String normalized = FORMAT_ALIASES.get(format.trim().toLowerCase());
		if (normalized == null) {
			throw new IllegalArgumentException("Unsupported image format: " + format);
		}
		return normalized;
	}

	public String contentTypeFor(String format) {
		String normalized = normalizeFormat(format);
		return FORMAT_CONTENT_TYPES.getOrDefault(normalized, "application/octet-stream");
	}
}
