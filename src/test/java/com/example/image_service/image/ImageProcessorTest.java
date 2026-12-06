package com.example.image_service.image;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.example.image_service.image.ImageProcessor.ImageInfo;
import com.example.image_service.image.ImageProcessor.ProcessedImage;
import com.example.image_service.image.TransformRequest.Crop;
import com.example.image_service.image.TransformRequest.Filters;
import com.example.image_service.image.TransformRequest.Resize;
import com.example.image_service.image.TransformRequest.Transformations;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;

class ImageProcessorTest {

	private final ImageProcessor processor = new ImageProcessor();

	@Test
	void inspectAndTransformImage() throws IOException {
		byte[] pngBytes = createSamplePng(40, 20);
		ImageInfo info = processor.inspect(pngBytes);
		assertThat(info.format()).isEqualTo("png");
		assertThat(info.contentType()).isEqualTo("image/png");
		assertThat(info.width()).isEqualTo(40);
		assertThat(info.height()).isEqualTo(20);

		TransformRequest request = new TransformRequest(
				new Transformations(
						new Resize(20, 10, false),
						new Crop(0, 0, 20, 20),
						90,
						true,
						true,
						"jpg",
						new Filters(true, false)),
				null, null, null, null, null, null, null);

		ProcessedImage result = processor.transform(pngBytes, "png", request);
		assertThat(result.format()).isEqualTo("jpeg");
		assertThat(result.contentType()).isEqualTo("image/jpeg");
		assertThat(result.width()).isEqualTo(10);
		assertThat(result.height()).isEqualTo(20);

		BufferedImage decoded = ImageIO.read(new ByteArrayInputStream(result.bytes()));
		assertThat(decoded).isNotNull();
		assertThat(decoded.getWidth()).isEqualTo(10);
		assertThat(decoded.getHeight()).isEqualTo(20);
	}

	@Test
	void rejectOutOfBoundsCrop() throws IOException {
		byte[] pngBytes = createSamplePng(20, 20);
		TransformRequest badCrop = new TransformRequest(
				new Transformations(null, new Crop(10, 10, 15, 15), null, null, null, null, null),
				null, null, null, null, null, null, null);

		assertThatThrownBy(() -> processor.transform(pngBytes, "png", badCrop))
				.isInstanceOf(IllegalArgumentException.class)
				.hasMessageContaining("exceeds image bounds");
	}

	private byte[] createSamplePng(int width, int height) throws IOException {
		BufferedImage img = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
		Graphics2D g = img.createGraphics();
		try {
			g.setColor(new Color(20, 120, 220, 200));
			g.fillRect(0, 0, width, height);
		} finally {
			g.dispose();
		}
		ByteArrayOutputStream out = new ByteArrayOutputStream();
		ImageIO.write(img, "png", out);
		return out.toByteArray();
	}
}
