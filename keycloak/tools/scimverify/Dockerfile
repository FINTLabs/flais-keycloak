FROM node:26-slim@sha256:0266f6c9d930c7e62881a56f737231ea23fc02b0e96703da0784a09032f71389

WORKDIR /app

RUN npm install -g scimverify

ENV BASE_URL=""
ENV CONFIG=""
ENV BEARER_TOKEN=""

CMD sh -c 'scimverify \
  --base-url "$BASE_URL" \
  --config "$CONFIG" \
  --skip-tls-verification \
  --auth-header "Bearer $BEARER_TOKEN"'
