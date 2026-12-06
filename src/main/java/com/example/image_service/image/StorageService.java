package com.example.image_service.image;

import jakarta.annotation.PostConstruct;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.MalformedURLException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.Resource;
import org.springframework.core.io.UrlResource;
import org.springframework.stereotype.Service;

/**
 * Manages local filesystem storage for uploaded and transformed image bytes.
 */
@Service
public class StorageService {

	private final Path rootLocation;

	public StorageService(@Value("${app.storage.dir:./uploads}") String storageDir) {
		this.rootLocation = Paths.get(storageDir).toAbsolutePath().normalize();
	}

	@PostConstruct
	void init() {
		try {
			Files.createDirectories(rootLocation);
		} catch (IOException ex) {
			throw new UncheckedIOException("Failed to initialize storage directory: " + rootLocation, ex);
		}
	}

	public String save(byte[] bytes, String format) {
		String safeExt = sanitizeExtension(format);
		String filename = UUID.randomUUID() + (safeExt.isEmpty() ? "" : "." + safeExt);
		Path target = resolveSafe(filename);
		try {
			Files.createDirectories(rootLocation);
			Files.write(target, bytes);
			return filename;
		} catch (IOException ex) {
			throw new UncheckedIOException("Failed to store image file", ex);
		}
	}

	public byte[] readBytes(String storedFilename) {
		Path target = resolveSafe(storedFilename);
		try {
			return Files.readAllBytes(target);
		} catch (IOException ex) {
			throw new UncheckedIOException("Failed to read stored image file: " + storedFilename, ex);
		}
	}

	public Resource loadAsResource(String storedFilename) {
		Path target = resolveSafe(storedFilename);
		if (!Files.exists(target)) {
			throw new IllegalStateException("Stored image file missing on disk: " + storedFilename);
		}
		try {
			Resource resource = new UrlResource(target.toUri());
			if (!resource.exists() || !resource.isReadable()) {
				throw new IllegalStateException("Stored image file is not readable: " + storedFilename);
			}
			return resource;
		} catch (MalformedURLException ex) {
			throw new IllegalStateException("Invalid file URI for " + storedFilename, ex);
		}
	}

	public void delete(String storedFilename) {
		Path target = resolveSafe(storedFilename);
		try {
			Files.deleteIfExists(target);
		} catch (IOException ex) {
			throw new UncheckedIOException("Failed to delete stored image file: " + storedFilename, ex);
		}
	}

	private Path resolveSafe(String filename) {
		if (filename == null || filename.isBlank()) {
			throw new IllegalArgumentException("Stored filename must not be blank");
		}
		Path resolved = rootLocation.resolve(filename).normalize();
		if (!resolved.startsWith(rootLocation)) {
			throw new IllegalArgumentException("Invalid file path outside storage root");
		}
		return resolved;
	}

	private String sanitizeExtension(String format) {
		if (format == null) {
			return "";
		}
		String cleaned = format.trim().toLowerCase().replaceAll("[^a-z0-9]", "");
		return cleaned;
	}
}
