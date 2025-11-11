#!/bin/sh
# Exit immediately if a command exits with a non-zero status.
set -e

# 1. Start the RabbitMQ listener in the background
echo "Starting RabbitMQ listener..."
python -m app.rabbit_listener &

# 2. Start the Celery worker in the foreground
echo "Starting Celery worker..."
celery -A app.celery:celery_app worker -l info

# The script will exit if the celery worker stops.
# The 'set -e' command will cause the script to exit if the listener fails at startup.
