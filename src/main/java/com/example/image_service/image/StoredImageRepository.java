package com.example.image_service.image;

import java.util.Optional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

/**
 * Repository for querying {@link StoredImage} metadata by owner.
 */
public interface StoredImageRepository extends JpaRepository<StoredImage, Long> {

	Page<StoredImage> findByOwnerUsername(String username, Pageable pageable);

	Optional<StoredImage> findByIdAndOwnerUsername(Long id, String username);
}
