# syntax=docker/dockerfile:1
FROM node:24.22.3-bookworm-slim@sha256:873f586f3794f52281bd039bf02c048a0be08fde619338f9941bad1eb6b34530 AS builder
WORKDIR /app
COPY frontend/package.json frontend/pnpm-lock.yaml ./
RUN corepack enable pnpm
RUN --mount=type=cache,target=/pnpm/store \
    pnpm install --frozen-lockfile --store-dir=/pnpm/store

COPY frontend/index.html frontend/tsconfig.json frontend/vite.config.ts ./
COPY frontend/public/ public/
COPY frontend/src/ src/
RUN pnpm run build

FROM nginx:1.31.8-alpine@sha256:fed7e14be83cbd2661a75cdc5b872d936cf155d46c327084d30b8df19ae88d72
RUN rm -f /etc/nginx/conf.d/default.conf /usr/share/nginx/html/*.html \
    && chown nginx:nginx /var/cache/nginx
COPY deploy/nginx/nginx.conf /etc/nginx/nginx.conf
COPY --from=builder --chown=0:0 /app/dist/ /usr/share/nginx/html/
USER 101:101
EXPOSE 443
ENTRYPOINT ["nginx", "-g", "daemon off; pid /tmp/nginx.pid;"]
