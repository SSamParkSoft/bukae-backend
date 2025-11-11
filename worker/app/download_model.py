# worker/app/download_model.py
import os
from faster_whisper import WhisperModel

# Docker 빌드 시 STT 모델을 미리 다운로드합니다.
def main():
    # 빌드 시점에는 환경 변수가 없으므로, 기본값을 사용하도록 수정
    model_size = os.getenv("WHISPER_MODEL_SIZE", "base")
    compute_type = os.getenv("WHISPER_COMPUTE_TYPE", "int8")
    device = os.getenv("WHISPER_DEVICE", "cpu")

    print(f"Downloading faster-whisper model: {model_size} (device: {device}, compute: {compute_type})")
    
    # 모델 다운로드를 트리거
    WhisperModel(
        model_size,
        device=device,
        compute_type=compute_type
    )
    
    print("Model download complete.")

if __name__ == "__main__":
    main()
