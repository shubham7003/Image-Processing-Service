package com.example.image_service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Path;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

@SpringBootTest
@AutoConfigureMockMvc
class ImageServiceIntegrationTest {

	@TempDir
	static Path tempStorageDir;

	@DynamicPropertySource
	static void configureTestProperties(DynamicPropertyRegistry registry) {
		registry.add("app.storage.dir", () -> tempStorageDir.toAbsolutePath().toString());
		registry.add("spring.datasource.url", () -> "jdbc:h2:mem:imagetestdb;DB_CLOSE_DELAY=-1");
	}

	@Autowired
	private MockMvc mockMvc;

	@Test
	void fullAuthUploadTransformOwnershipAndDeleteFlow() throws Exception {
		// Static frontend is publicly accessible, while /api/images requires JWT
		mockMvc.perform(get("/"))
				.andExpect(status().isOk());
		mockMvc.perform(get("/index.html"))
				.andExpect(status().isOk());

		// Unauthenticated request is rejected
		mockMvc.perform(get("/api/images"))
				.andExpect(status().isUnauthorized());

		// Register Alice and Bob
		String aliceToken = registerAndGetToken("alice", "secret123");
		String bobToken = registerAndGetToken("bob", "secret123");

		// Duplicate username returns 409
		mockMvc.perform(post("/api/auth/register")
				.contentType(MediaType.APPLICATION_JSON)
				.content("{\"username\":\"alice\",\"password\":\"secret123\"}"))
				.andExpect(status().isConflict());

		// Login works and wrong password fails
		mockMvc.perform(post("/api/auth/login")
				.contentType(MediaType.APPLICATION_JSON)
				.content("{\"username\":\"alice\",\"password\":\"secret123\"}"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.token").isNotEmpty());

		mockMvc.perform(post("/api/auth/login")
				.contentType(MediaType.APPLICATION_JSON)
				.content("{\"username\":\"alice\",\"password\":\"wrongpass\"}"))
				.andExpect(status().isUnauthorized());

		// Upload PNG image as Alice
		byte[] pngBytes = createPng(32, 16);
		MockMultipartFile file = new MockMultipartFile("file", "sample.png", "image/png", pngBytes);

		MvcResult uploadResult = mockMvc.perform(multipart("/api/images")
				.file(file)
				.header("Authorization", "Bearer " + aliceToken))
				.andExpect(status().isCreated())
				.andExpect(jsonPath("$.originalFilename").value("sample.png"))
				.andExpect(jsonPath("$.format").value("png"))
				.andExpect(jsonPath("$.width").value(32))
				.andExpect(jsonPath("$.height").value(16))
				.andReturn();

		Number idNum = JsonPath.read(uploadResult.getResponse().getContentAsString(), "$.id");
		long imageId = idNum.longValue();

		// List & metadata
		mockMvc.perform(get("/api/images")
				.header("Authorization", "Bearer " + aliceToken))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.content[0].id").value(imageId));

		mockMvc.perform(get("/api/images/" + imageId + "/meta")
				.header("Authorization", "Bearer " + aliceToken))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.id").value(imageId));

		// Download raw bytes
		MvcResult downloadResult = mockMvc.perform(get("/api/images/" + imageId)
				.header("Authorization", "Bearer " + aliceToken))
				.andExpect(status().isOk())
				.andExpect(content().contentType(MediaType.IMAGE_PNG))
				.andReturn();
		assertThat(downloadResult.getResponse().getContentAsByteArray()).isEqualTo(pngBytes);

		// Bob cannot access or delete Alice's image
		mockMvc.perform(get("/api/images/" + imageId)
				.header("Authorization", "Bearer " + bobToken))
				.andExpect(status().isForbidden());

		mockMvc.perform(delete("/api/images/" + imageId)
				.header("Authorization", "Bearer " + bobToken))
				.andExpect(status().isForbidden());

		// Transform Alice's image (resize + grayscale + jpeg)
		MvcResult transformResult = mockMvc.perform(post("/api/images/" + imageId + "/transform")
				.header("Authorization", "Bearer " + aliceToken)
				.contentType(MediaType.APPLICATION_JSON)
				.content("""
						{
						  "transformations": {
						    "resize": { "width": 16, "height": 8 },
						    "format": "jpeg",
						    "filters": { "grayscale": true }
						  }
						}
						"""))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.format").value("jpeg"))
				.andExpect(jsonPath("$.width").value(16))
				.andExpect(jsonPath("$.height").value(8))
				.andReturn();

		Number transformedIdNum = JsonPath.read(transformResult.getResponse().getContentAsString(), "$.id");
		long transformedId = transformedIdNum.longValue();

		mockMvc.perform(get("/api/images/" + transformedId)
				.header("Authorization", "Bearer " + aliceToken))
				.andExpect(status().isOk())
				.andExpect(content().contentType(MediaType.IMAGE_JPEG));

		// Delete original image and verify 404
		mockMvc.perform(delete("/api/images/" + imageId)
				.header("Authorization", "Bearer " + aliceToken))
				.andExpect(status().isNoContent());

		mockMvc.perform(get("/api/images/" + imageId + "/meta")
				.header("Authorization", "Bearer " + aliceToken))
				.andExpect(status().isNotFound());
	}

	private String registerAndGetToken(String username, String password) throws Exception {
		MvcResult result = mockMvc.perform(post("/api/auth/register")
				.contentType(MediaType.APPLICATION_JSON)
				.content("{\"username\":\"" + username + "\",\"password\":\"" + password + "\"}"))
				.andExpect(status().isCreated())
				.andReturn();
		return JsonPath.read(result.getResponse().getContentAsString(), "$.token");
	}

	private byte[] createPng(int width, int height) throws IOException {
		BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
		Graphics2D g = image.createGraphics();
		try {
			g.setColor(Color.BLUE);
			g.fillRect(0, 0, width, height);
		} finally {
			g.dispose();
		}
		ByteArrayOutputStream out = new ByteArrayOutputStream();
		ImageIO.write(image, "png", out);
		return out.toByteArray();
	}
}
