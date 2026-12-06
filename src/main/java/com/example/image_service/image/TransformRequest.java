package com.example.image_service.image;

import jakarta.validation.Valid;

/**
 * Request payload for transforming an existing image. Supports either a nested
 * {@code transformations} object or top-level transformation fields.
 */
public record TransformRequest(
		@Valid Transformations transformations,
		@Valid Resize resize,
		@Valid Crop crop,
		Integer rotate,
		Boolean flip,
		Boolean mirror,
		String format,
		@Valid Filters filters) {

	public record Transformations(
			@Valid Resize resize,
			@Valid Crop crop,
			Integer rotate,
			Boolean flip,
			Boolean mirror,
			String format,
			@Valid Filters filters) {
	}

	public record Resize(Integer width, Integer height, Boolean keepAspectRatio) {
	}

	public record Crop(Integer x, Integer y, Integer width, Integer height) {
	}

	public record Filters(Boolean grayscale, Boolean sepia) {
	}

	/**
	 * Resolves the effective {@link Transformations} block from either the nested
	 * wrapper or top-level fields.
	 */
	public Transformations resolvedTransformations() {
		if (transformations != null) {
			return transformations;
		}
		return new Transformations(resize, crop, rotate, flip, mirror, format, filters);
	}
}
