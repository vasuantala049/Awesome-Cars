# syntax=docker/dockerfile:1

FROM node:22-alpine AS build
WORKDIR /src

RUN --mount=type=bind,source=package.json,target=package.json \
    --mount=type=bind,source=package-lock.json,target=package-lock.json \
    --mount=type=secret,id=npmrc,target=/root/.npmrc,required=false \
    --mount=type=cache,target=/root/.npm \
    npm ci

COPY . .
RUN npm run build

FROM nginxinc/nginx-unprivileged:1.27-alpine AS runtime
LABEL org.opencontainers.image.source="https://github.com/vasuantala049/Awesome-Cars"

WORKDIR /usr/share/nginx/html
COPY --link --chown=101:101 nginx.conf /etc/nginx/conf.d/default.conf
COPY --from=build --link --chown=101:101 /src/dist ./

USER 101
EXPOSE 8080
CMD ["nginx", "-g", "daemon off;"]
