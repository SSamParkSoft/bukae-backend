# Bukae Backend - Agent Instructions

This repository is a monorepo containing a Spring Boot API Server and a Python Celery Worker.
The system is designed for high-throughput asynchronous video processing.

## 📂 Project Structure

- `/api-server`: Java 21 + Spring Boot 3.x (REST API, Business Logic)
- `/worker`: Python 3.x + Celery (Video Processing, FFmpeg)
- `/docker-compose.yml`: Local infrastructure (RabbitMQ, DB, etc.)

---

## ☕ API Server (Java/Spring Boot)

### 🛠 Build & Test Commands (Run from `/api-server`)

- **Build**: `./gradlew build -x test` (Skip tests for fast build)
- **Run Tests**:
  - All tests: `./gradlew test`
  - Single Class: `./gradlew test --tests "com.java.bukae.studio.controller.ScriptControllerTest"`
  - Single Method: `./gradlew test --tests "*.ScriptControllerTest.methodName"`
- **Run App**: `./gradlew bootRun`

### 🎨 Code Style & Conventions

- **Language**: Java 21
- **Framework**: Spring Boot 3.5.8
- **Naming**:
  - Classes: `PascalCase`
  - Methods/Variables: `camelCase`
  - Constants: `UPPER_SNAKE_CASE`
  - Test Methods: `methodName_expectedBehavior_whenCondition` (e.g., `generateScript_shouldReturn200_whenValidRequest`)
- **Formatting**:
  - Indentation: 4 spaces
  - Braces: K&R style (same line)
  - Imports: Avoid `.*` imports.
- **Architecture**:
  - Layered: Controller -> Service -> Repository
  - DTOs: Use Records or Lombok `@Data`/`@Builder` for DTOs. Separate Request/Response DTOs.
  - Validation: Use `jakarta.validation` annotations (`@NotNull`, `@Size`) in DTOs.
- **Error Handling**:
  - Use `@RestControllerAdvice` for global exception handling.
  - Throw custom exceptions (e.g., `BusinessException`) rather than generic RuntimeExceptions.
- **Testing**:
  - Use **JUnit 5** & **Mockito**.
  - Use `@WebMvcTest` for Controller slice tests.
  - Use `@MockitoBean` (Spring Boot 3.4+) instead of `@MockBean`.
  - Use BDDMockito (`given/willReturn`) instead of standard Mockito (`when/thenReturn`).

---

## 🐍 Worker (Python/Celery)

### 🛠 Build & Test Commands (Run from `/worker`)

- **Setup**: `pip install -r requirements.txt`
- **Run Tests**:
  - All tests: `pytest`
  - Single File: `pytest tests/test_dtos.py`
  - With Output: `pytest -s`
- **Run Worker**: `celery -A src.celery_app worker --loglevel=info`

### 🎨 Code Style & Conventions

- **Language**: Python 3.x
- **Framework**: Celery 5.6, Pydantic 2.x
- **Naming**:
  - Functions/Variables: `snake_case`
  - Classes: `PascalCase`
  - Global Constants: `UPPER_SNAKE_CASE`
- **Type Hints**: **MANDATORY**. Use `typing` and Pydantic models.
  ```python
  def process_video(task_id: str, data: VideoJobPayload) -> str: ...
  ```
- **Formatting**:
  - Indentation: 4 spaces
  - Follow **PEP 8**.
- **Logging**:
  - Do NOT use `print()`. Use `src.logger.get_logger`.
  - Pass `job_id` to logger for tracing.
- **Error Handling**:
  - Wrap task logic in `try-except`.
  - Log full stack traces: `logger.error("...", exc_info=True)`.
  - Return explicit error codes/strings from tasks if they fail.

---

## 🚨 Critical Rules (Global)

1.  **Monorepo Awareness**: Always check which directory you are in (`/api-server` or `/worker`). Use `workdir` parameter in tools accordingly.
2.  **No Type Suppression**: Never use `@ts-ignore`, `(type as any)`, or bare `except Exception:` (unless logging).
3.  **Git Operations**: Only commit when explicitly asked.
4.  **Dependencies**: Prefer existing libraries.
    - Java: Resilience4j, Bucket4j, QueryDSL
    - Python: ffmpeg-python, Pillow, Pydantic
