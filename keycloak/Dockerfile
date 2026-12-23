FROM quay.io/keycloak/keycloak:26.8.3@sha256:d4b6ba7b426d96b94d4b47d631d6eaa435c86a4857785491522aec92c51bc222 AS keycloak-base

# -----------------------------
# Stage: FLAIS Keycloak builder
# -----------------------------
FROM gradle:9.9.4-jdk21@sha256:19299915aea1616dbc8d366516f60ca5f7c0d6f150b36146c9ba00bb801e2ed2 AS flais-keycloak-builder
WORKDIR /flais-keycloak

ENV GRADLE_USER_HOME=/home/gradle/.gradle

COPY settings.gradle.kts Dockerfile ./
COPY build.gradle.kts ./
COPY gradle gradle
COPY gradlew gradlew
COPY gradlew.bat gradlew.bat

RUN --mount=type=cache,target=/home/gradle/.gradle \
    ./gradlew --no-daemon --version

COPY libs/flais-provider/build.gradle.kts libs/flais-provider/
COPY libs/flais-scim-server/build.gradle.kts libs/flais-scim-server/

RUN --mount=type=cache,target=/home/gradle/.gradle \
    ./gradlew --no-daemon \
        :libs:flais-provider:dependencies \
        :libs:flais-scim-server:dependencies

COPY libs/flais-provider/src libs/flais-provider/src
COPY libs/flais-scim-server/src libs/flais-scim-server/src

RUN --mount=type=cache,target=/home/gradle/.gradle \
    ./gradlew --no-daemon --configuration-cache \
        :libs:flais-provider:build \
        :libs:flais-scim-server:build \
        -x test \
    && mkdir -p /flais-keycloak-jars \
    && cp libs/flais-provider/build/libs/*.jar /flais-keycloak-jars/ \
    && cp libs/flais-scim-server/build/libs/*.jar /flais-keycloak-jars/

# ---------------------------
# Stage: FLAIS theme builder
# ---------------------------
FROM node:26-alpine@sha256:6bd9ab43c0ec0190ca7b2d193906cb8b7edf6e7f4afa43ddeccd6452710bffb5 AS flais-theme-builder
WORKDIR /flais-theme

RUN apk add --no-cache maven openjdk21-jdk

COPY libs/flais-theme/package.json libs/flais-theme/package-lock.json ./

RUN --mount=type=cache,target=/root/.npm \
    npm ci

COPY libs/flais-theme/ ./

RUN --mount=type=cache,target=/root/.npm \
    npm run build-keycloak-theme

# -------------------------
# Stage: Keycloak builder
# -------------------------
FROM keycloak-base AS keycloak-builder
WORKDIR /opt/keycloak

ENV KC_DB=postgres
ENV KC_HEALTH_ENABLED=true
ENV KC_METRICS_ENABLED=true
ENV KC_EVENT_METRICS_USER_ENABLED=true

COPY --from=flais-keycloak-builder /flais-keycloak-jars/*.jar /opt/keycloak/providers/

COPY --from=flais-theme-builder /flais-theme/dist_keycloak/flais-theme.jar /opt/keycloak/providers/

RUN /opt/keycloak/bin/kc.sh build

# -------------------------
# Stage: Keycloak runtime
# -------------------------
FROM keycloak-base
COPY --from=keycloak-builder /opt/keycloak/ /opt/keycloak/

ENTRYPOINT ["/opt/keycloak/bin/kc.sh"]
