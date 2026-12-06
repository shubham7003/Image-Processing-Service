package com.example.image_service.image;

import com.example.image_service.image.ImageProcessor.ImageInfo;
import com.example.image_service.image.ImageProcessor.ProcessedImage;
import com.example.image_service.user.User;
import com.example.image_service.user.UserRepository;
import java.io.IOException;
import java.nio.file.Paths;
import org.springframework.core.io.Resource;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

/**
 * Coordinates image uploads, ownership checks, metadata persistence, and transformations.
 */
@Service
public class ImageService {

	private final StoredImageRepository storedImageRepository;
	private final UserRepository userRepository;
	private final StorageService storageService;
	private final ImageProcessor imageProcessor;

	public ImageService(
			StoredImageRepository storedImageRepository,
			UserRepository userRepository,
			StorageService storageService,
			ImageProcessor imageProcessor) {
		this.storedImageRepository = storedImageRepository;
		this.userRepository = userRepository;
		this.storageService = storageService;
		this.imageProcessor = imageProcessor;
	}

	public record ImageDownload(Resource resource, String contentType, String originalFilename) {
	}

	@Transactional
	public ImageResponse upload(MultipartFile file, String username) {
		if (file == null || file.isEmpty()) {
			throw new IllegalArgumentException("Uploaded file must not be empty");
		}
		User owner = findUserOrThrow(username);
		byte[] bytes = readMultipartBytes(file);
		ImageInfo info = imageProcessor.inspect(bytes);

		String originalFilename = sanitizeOriginalFilename(file.getOriginalFilename(), info.format());
		String storedFilename = storageService.save(bytes, info.format());
		try {
			StoredImage entity = new StoredImage(
					owner,
					originalFilename,
					storedFilename,
					info.contentType(),
					info.format(),
					bytes.length,
					info.width(),
					info.height());
			return ImageResponse.from(storedImageRepository.save(entity));
		} catch (RuntimeException ex) {
			storageService.delete(storedFilename);
			throw ex;
		}
	}

	@Transactional(readOnly = true)
	public Page<ImageResponse> listImages(String username, Pageable pageable) {
		return storedImageRepository.findByOwnerUsername(username, pageable)
				.map(ImageResponse::from);
	}

	@Transactional(readOnly = true)
	public ImageResponse getMetadata(Long id, String username) {
		StoredImage image = requireOwnedImage(id, username);
		return ImageResponse.from(image);
	}

	@Transactional(readOnly = true)
	public ImageDownload loadImage(Long id, String username) {
		StoredImage image = requireOwnedImage(id, username);
		Resource resource = storageService.loadAsResource(image.getStoredFilename());
		return new ImageDownload(resource, image.getContentType(), image.getOriginalFilename());
	}

	@Transactional
	public ImageResponse transform(Long id, TransformRequest request, String username) {
		StoredImage source = requireOwnedImage(id, username);
		byte[] sourceBytes = storageService.readBytes(source.getStoredFilename());
		ProcessedImage processed = imageProcessor.transform(sourceBytes, source.getFormat(), request);

		String transformedFilename = buildTransformedFilename(source.getOriginalFilename(), processed.format());
		String storedFilename = storageService.save(processed.bytes(), processed.format());
		try {
			StoredImage transformed = new StoredImage(
					source.getOwner(),
					transformedFilename,
					storedFilename,
					processed.contentType(),
					processed.format(),
					processed.bytes().length,
					processed.width(),
					processed.height());
			return ImageResponse.from(storedImageRepository.save(transformed));
		} catch (RuntimeException ex) {
			storageService.delete(storedFilename);
			throw ex;
		}
	}

	@Transactional
	public void delete(Long id, String username) {
		StoredImage image = requireOwnedImage(id, username);
		String storedFilename = image.getStoredFilename();
		storedImageRepository.delete(image);
		storageService.delete(storedFilename);
	}

	private StoredImage requireOwnedImage(Long id, String username) {
		StoredImage image = storedImageRepository.findById(id)
				.orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Image not found"));
		if (!image.getOwner().getUsername().equals(username)) {
			throw new AccessDeniedException("You do not have permission to access this image");
		}
		return image;
	}

	private User findUserOrThrow(String username) {
		return userRepository.findByUsername(username)
				.orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Authenticated user not found"));
	}

	private byte[] readMultipartBytes(MultipartFile file) {
		try {
			return file.getBytes();
		} catch (IOException ex) {
			throw new IllegalArgumentException("Failed to read uploaded file bytes", ex);
		}
	}

	private String sanitizeOriginalFilename(String rawFilename, String fallbackExt) {
		if (rawFilename == null || rawFilename.isBlank()) {
			return "image." + fallbackExt;
		}
		String base = Paths.get(rawFilename).getFileName().toString().trim();
		return base.isEmpty() ? "image." + fallbackExt : base;
	}

	private String buildTransformedFilename(String originalFilename, String format) {
		int dotIndex = originalFilename.lastIndexOf('.');
		String stem = dotIndex > 0 ? originalFilename.substring(0, dotIndex) : originalFilename;
		return stem + "_transformed." + format;
	}
}
