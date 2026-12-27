FROM python:3.11-slim

WORKDIR /app
COPY server ./server
COPY web ./web

ENV PYTHONUNBUFFERED=1
ENV AEGIS_HOST=0.0.0.0
ENV PORT=8765

EXPOSE 8765
CMD ["python", "server/app.py"]
