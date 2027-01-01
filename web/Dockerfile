FROM node:26-alpine AS build
WORKDIR /build
COPY package.json package-lock.json ./
RUN --mount=type=cache,target=/root/.npm npm ci --no-audit --no-fund
COPY . .
# O Vite grava o endereço no JavaScript: trocar exige novo build.
ARG VITE_API_URL=http://localhost:8080
ENV VITE_API_URL=$VITE_API_URL
RUN npm run build
# A CSP libera só a origem (sem caminho) da mesma api usada no build.
RUN origin=$(printf '%s' "$VITE_API_URL" | grep -oE '^https?://[A-Za-z0-9.-]+(:[0-9]+)?') \
    && sed "s|__API_ORIGIN__|$origin|" nginx.conf > /tmp/default.conf

FROM nginxinc/nginx-unprivileged:stable-alpine
COPY --from=build /tmp/default.conf /etc/nginx/conf.d/default.conf
COPY --from=build /build/dist /usr/share/nginx/html
# Numérico para o usuário sem privilégios ficar explícito (nginx da imagem).
USER 101:101
EXPOSE 8080
