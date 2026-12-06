package com.example.image_service.image;

import java.time.Instant;

/**
 * API representation of a stored image's metadata and download URL.
 */
public record ImageResponse(
		Long id,
		String originalFilename,
		String contentType,
		String format,
		long sizeBytes,
		int width,
		int height,
		String url,
		Instant createdAt,
		Instant updatedAt) {

	public static ImageResponse from(StoredImage image) {
		return new ImageResponse(
				image.getId(),
				image.getOriginalFilename(),
				image.getContentType(),
				image.getFormat(),
				image.getSizeBytes(),
				image.getWidth(),
				image.getHeight(),
				"/api/images/" + image.getId(),
				image.getCreatedAt(),
				image.getUpdatedAt());
	}
}
