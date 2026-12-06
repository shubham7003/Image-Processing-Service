package com.example.image_service.auth;

import com.example.image_service.security.JwtService;
import com.example.image_service.user.User;
import com.example.image_service.user.UserRepository;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/**
 * Handles user registration and JWT login endpoints.
 */
@RestController
@RequestMapping("/api/auth")
public class AuthController {

	private final UserRepository userRepository;
	private final PasswordEncoder passwordEncoder;
	private final JwtService jwtService;

	public AuthController(
			UserRepository userRepository,
			PasswordEncoder passwordEncoder,
			JwtService jwtService) {
		this.userRepository = userRepository;
		this.passwordEncoder = passwordEncoder;
		this.jwtService = jwtService;
	}

	public record AuthRequest(
			@NotBlank(message = "Username is required")
			@Size(min = 3, max = 100, message = "Username must be between 3 and 100 characters")
			String username,

			@NotBlank(message = "Password is required")
			@Size(min = 6, max = 100, message = "Password must be between 6 and 100 characters")
			String password) {
	}

	public record LoginRequest(
			@NotBlank(message = "Username is required")
			String username,

			@NotBlank(message = "Password is required")
			String password) {
	}

	public record AuthResponse(String username, String token) {
	}

	@PostMapping("/register")
	public ResponseEntity<AuthResponse> register(@Valid @RequestBody AuthRequest request) {
		String normalizedUsername = request.username().trim();
		if (userRepository.existsByUsername(normalizedUsername)) {
			throw new ResponseStatusException(HttpStatus.CONFLICT, "Username is already taken");
		}

		User user = new User(normalizedUsername, passwordEncoder.encode(request.password()));
		userRepository.save(user);

		String token = jwtService.generateToken(user.getUsername());
		return ResponseEntity.status(HttpStatus.CREATED).body(new AuthResponse(user.getUsername(), token));
	}

	@PostMapping("/login")
	public ResponseEntity<AuthResponse> login(@Valid @RequestBody LoginRequest request) {
		String normalizedUsername = request.username().trim();
		User user = userRepository.findByUsername(normalizedUsername)
				.orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Invalid username or password"));

		if (!passwordEncoder.matches(request.password(), user.getPasswordHash())) {
			throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Invalid username or password");
		}

		String token = jwtService.generateToken(user.getUsername());
		return ResponseEntity.ok(new AuthResponse(user.getUsername(), token));
	}
}
