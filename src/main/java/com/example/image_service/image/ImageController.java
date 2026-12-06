package com.example.image_service.image;

import com.example.image_service.image.ImageService.ImageDownload;
import jakarta.validation.Valid;
import org.springframework.core.io.Resource;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

/**
 * REST endpoints for uploading, listing, retrieving, transforming, and deleting images.
 */
@RestController
@RequestMapping("/api/images")
public class ImageController {

	private static final int MAX_PAGE_SIZE = 100;

	private final ImageService imageService;

	public ImageController(ImageService imageService) {
		this.imageService = imageService;
	}

	@PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
	public ResponseEntity<ImageResponse> upload(
			@RequestParam("file") MultipartFile file,
			Authentication authentication) {
		ImageResponse created = imageService.upload(file, authentication.getName());
		return ResponseEntity.status(HttpStatus.CREATED).body(created);
	}

	@GetMapping
	public Page<ImageResponse> list(
			@RequestParam(defaultValue = "0") int page,
			@RequestParam(defaultValue = "10") int limit,
			Authentication authentication) {
		int safePage = Math.max(0, page);
		int safeLimit = Math.min(Math.max(1, limit), MAX_PAGE_SIZE);
		Pageable pageable = PageRequest.of(safePage, safeLimit, Sort.by(Sort.Direction.DESC, "createdAt"));
		return imageService.listImages(authentication.getName(), pageable);
	}

	@GetMapping("/{id}")
	public ResponseEntity<Resource> download(@PathVariable Long id, Authentication authentication) {
		ImageDownload download = imageService.loadImage(id, authentication.getName());
		MediaType mediaType = MediaType.parseMediaType(download.contentType());
		ContentDisposition disposition = ContentDisposition.inline()
				.filename(download.originalFilename())
				.build();

		return ResponseEntity.ok()
				.contentType(mediaType)
				.header(HttpHeaders.CONTENT_DISPOSITION, disposition.toString())
				.body(download.resource());
	}

	@GetMapping("/{id}/meta")
	public ImageResponse metadata(@PathVariable Long id, Authentication authentication) {
		return imageService.getMetadata(id, authentication.getName());
	}

	@PostMapping("/{id}/transform")
	public ImageResponse transform(
			@PathVariable Long id,
			@Valid @RequestBody TransformRequest request,
			Authentication authentication) {
		return imageService.transform(id, request, authentication.getName());
	}

	@DeleteMapping("/{id}")
	public ResponseEntity<Void> delete(@PathVariable Long id, Authentication authentication) {
		imageService.delete(id, authentication.getName());
		return ResponseEntity.noContent().build();
	}
}
