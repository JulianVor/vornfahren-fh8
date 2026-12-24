# Oberflaeche bauen und mit Caddy ausliefern; Caddy reicht /api weiter und kuemmert sich um HTTPS
FROM node:24-slim AS build
WORKDIR /build
COPY frontend/package.json frontend/package-lock.json ./
RUN npm ci --no-audit --no-fund
COPY frontend/ .
RUN npx ng build

FROM caddy:2-alpine
COPY server/Caddyfile /etc/caddy/Caddyfile
COPY --from=build /build/dist/frontend/browser /srv
