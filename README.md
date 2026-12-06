# Image Processing Service

A Spring Boot RESTful service and single-file web studio for uploading, storing, inspecting, transforming, and managing images with stateless JWT authentication.

## Tech Stack

* **Java 21** & **Spring Boot 4.2.0** (Web MVC, Spring Security, Spring Data JPA, Bean Validation)
* **JWT Authentication:** `jjwt` (`0.12.6`) with HMAC-SHA signing and BCrypt password hashing
* **Database:** H2 file-backed database (`./data/imagedb`) via Hibernate / JPA
* **Image Processing:** Standard JDK `javax.imageio.ImageIO` & `java.awt.Graphics2D` (zero native/external imaging binaries required)
* **Frontend:** Single-file HTML/CSS/JavaScript studio served from `src/main/resources/static/index.html`

---

## Entity-Relationship (ER) Diagram

```mermaid
erDiagram
    USERS {
        BIGINT id PK
        VARCHAR username UK "Unique, max 100 chars, not null"
        VARCHAR password_hash "BCrypt hash, not null"
        TIMESTAMP created_at "Not null, immutable"
    }

    STORED_IMAGES {
        BIGINT id PK
        BIGINT user_id FK "References USERS.id, not null"
        VARCHAR original_filename "Sanitized upload filename, not null"
        VARCHAR stored_filename UK "UUID-based filename on disk, not null"
        VARCHAR content_type "MIME type (e.g. image/png), not null"
        VARCHAR format "Normalized format (png, jpeg, gif, bmp)"
        BIGINT size_bytes "File size in bytes"
        INT width "Image width in pixels"
        INT height "Image height in pixels"
        TIMESTAMP created_at "Not null, immutable"
        TIMESTAMP updated_at "Not null"
    }

    USERS ||--o{ STORED_IMAGES : "owns"
```

---

## Software Architecture Diagram

```mermaid
flowchart TB
    Client["Client / Browser Studio (index.html)"]

    subgraph Security["Security Layer"]
        FilterChain["SecurityConfig (Stateless FilterChain)"]
        JwtFilter["JwtAuthFilter"]
        JwtSvc["JwtService"]
    end

    subgraph Web["Web / API Layer"]
        AuthCtrl["AuthController (/api/auth)"]
        ImgCtrl["ImageController (/api/images)"]
        ExHandler["GlobalExceptionHandler (@RestControllerAdvice)"]
    end

    subgraph Domain["Service & Processing Layer"]
        ImgSvc["ImageService (Ownership & Orchestration)"]
        ImgProc["ImageProcessor (ImageIO & Graphics2D)"]
        StoreSvc["StorageService (Safe Path Resolution)"]
    end

    subgraph Persistence["Persistence & Storage"]
        UserRepo["UserRepository"]
        ImgRepo["StoredImageRepository"]
        H2[("H2 Database (./data/imagedb)")]
        Disk[("Local Filesystem (./uploads)")]
    end

    Client -->|"HTTP + Bearer JWT"| FilterChain
    FilterChain --> JwtFilter
    JwtFilter -->|"Verify token"| JwtSvc
    JwtFilter -->|"Check user exists"| UserRepo
    JwtFilter --> AuthCtrl
    JwtFilter --> ImgCtrl

    AuthCtrl -->|"Hash / Verify Password"| UserRepo
    AuthCtrl -->|"Issue JWT"| JwtSvc

    ImgCtrl --> ImgSvc
    Web -.->|"Exceptions"| ExHandler

    ImgSvc --> UserRepo
    ImgSvc --> ImgRepo
    ImgSvc --> ImgProc
    ImgSvc --> StoreSvc

    UserRepo --> H2
    ImgRepo --> H2
    StoreSvc --> Disk
```

---

## Request & Transformation Flow

```mermaid
sequenceDiagram
    actor User
    participant UI as Browser / Client
    participant Auth as AuthController
    participant Sec as JwtAuthFilter
    participant Ctrl as ImageController
    participant Svc as ImageService
    participant Proc as ImageProcessor
    participant Disk as StorageService
    participant DB as StoredImageRepository

    User->>UI: Register or Sign In
    UI->>Auth: POST /api/auth/login
    Auth-->>UI: 200 OK { username, token }

    User->>UI: Upload Image
    UI->>Ctrl: POST /api/images (Bearer JWT + multipart file)
    Ctrl->>Sec: Validate JWT & load principal
    Ctrl->>Svc: upload(file, username)
    Svc->>Proc: inspect(bytes)
    Proc-->>Svc: format, contentType, width, height
    Svc->>Disk: save(bytes, format)
    Svc->>DB: save(StoredImage)
    Svc-->>UI: 201 Created (ImageResponse)

    User->>UI: Apply Transformations
    UI->>Ctrl: POST /api/images/{id}/transform (Bearer JWT + JSON)
    Ctrl->>Svc: transform(id, request, username)
    Svc->>DB: Verify ownership
    Svc->>Disk: readBytes(storedFilename)
    Svc->>Proc: transform(bytes, format, request)
    Proc-->>Svc: ProcessedImage (bytes, dims, format)
    Svc->>Disk: save(processedBytes, format)
    Svc->>DB: save(new StoredImage)
    Svc-->>UI: 200 OK (ImageResponse)
```

---

## Project Structure

```text
src/
├── main/
│   ├── java/com/example/image_service/
│   │   ├── ImageServiceApplication.java
│   │   ├── GlobalExceptionHandler.java
│   │   ├── auth/
│   │   │   └── AuthController.java
│   │   ├── security/
│   │   │   ├── JwtAuthFilter.java
│   │   │   ├── JwtService.java
│   │   │   └── SecurityConfig.java
│   │   ├── user/
│   │   │   ├── User.java
│   │   │   └── UserRepository.java
│   │   └── image/
│   │       ├── ImageController.java
│   │       ├── ImageProcessor.java
│   │       ├── ImageResponse.java
│   │       ├── ImageService.java
│   │       ├── StorageService.java
│   │       ├── StoredImage.java
│   │       ├── StoredImageRepository.java
│   │       └── TransformRequest.java
│   └── resources/
│       ├── application.properties
│       └── static/
│           └── index.html
└── test/
    └── java/com/example/image_service/
        ├── ImageServiceApplicationTests.java
        ├── ImageServiceIntegrationTest.java
        └── image/
            └── ImageProcessorTest.java
```

---

## API Endpoints

### Authentication (Public)

| Method | Endpoint | Description |
| :--- | :--- | :--- |
| `POST` | `/api/auth/register` | Register a new user and receive a JWT |
| `POST` | `/api/auth/login` | Authenticate an existing user and receive a JWT |

### Images (`Authorization: Bearer <token>` required)

| Method | Endpoint | Description |
| :--- | :--- | :--- |
| `POST` | `/api/images` | Upload an image (`multipart/form-data`, part name `file`) |
| `GET` | `/api/images?page=0&limit=10` | Paginated list of the authenticated user's images |
| `GET` | `/api/images/{id}` | Download the raw image binary |
| `GET` | `/api/images/{id}/meta` | Retrieve image metadata (`ImageResponse`) |
| `POST` | `/api/images/{id}/transform` | Apply transformations and save the processed image |
| `DELETE` | `/api/images/{id}` | Delete image metadata and its stored file |

#### Example Transform Request (`POST /api/images/{id}/transform`)

```json
{
  "transformations": {
    "resize": {
      "width": 800,
      "height": 600,
      "keepAspectRatio": true
    },
    "crop": {
      "x": 0,
      "y": 0,
      "width": 400,
      "height": 400
    },
    "rotate": 90,
    "flip": false,
    "mirror": true,
    "format": "png",
    "filters": {
      "grayscale": true,
      "sepia": false
    }
  }
}
```

Supported image formats: `png`, `jpeg` (`jpg`), `gif`, `bmp`.

---

## Getting Started

### Prerequisites

* **Java 21** (`JAVA_HOME` configured)

### Run the Application

```bash
# Linux / macOS
./mvnw spring-boot:run
```

```powershell
# Windows PowerShell
.\mvnw.cmd spring-boot:run
```

Open **`http://localhost:8080`** in your browser to use the Image Service Studio.

### Run Tests

```bash
./mvnw test
```

> [!IMPORTANT]
> Before deploying to production, replace `app.jwt.secret` in `src/main/resources/application.properties` with a strong, randomly generated secret of at least 32 characters (or supply it via environment variables).
