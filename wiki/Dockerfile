# The whole app in one image: the Vue frontend is built first, then served by the API.

FROM node:22-alpine AS web
WORKDIR /web
COPY frontend/package.json frontend/package-lock.json ./
RUN npm ci
COPY frontend/ ./
RUN npm run build

FROM python:3.13-slim
WORKDIR /app
COPY backend/requirements.txt ./
RUN pip install --no-cache-dir -r requirements.txt
COPY backend/ ./
COPY --from=web /web/dist ./static
COPY wiki/ ./wiki
ENV STATIC_DIR=/app/static WIKI_DIR=/app/wiki
EXPOSE 8000
# the database is brought up to date, then the API starts
CMD ["sh", "-c", "python -m alembic upgrade head && exec python -m uvicorn app.main:app --host 0.0.0.0 --port 8000"]
