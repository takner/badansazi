FROM node:26.15.1-bookworm-slim AS build
WORKDIR /work/web/server
COPY web/server/package*.json ./
RUN npm ci --ignore-scripts --no-fund --no-audit
COPY core/data/schemas/ /work/core/data/schemas/
COPY web/server/tsconfig.json web/server/schema.mjs ./
COPY web/server/src/ src/
RUN npm run build && npm prune --omit=dev --ignore-scripts --no-audit --no-fund

FROM python:3.13-slim-bookworm AS resources
WORKDIR /work/web/app
COPY app/ /work/app/
COPY core/data/src/main/assets/ /work/core/data/src/main/assets/
COPY web/app/scripts/assets.py scripts/
COPY web/app/icons/ icons/
COPY web/app/retired/ retired/
COPY web/program/ ../program/
RUN python3 scripts/assets.py

FROM node:26.15.1-bookworm-slim AS frontend
WORKDIR /work/web/app
COPY web/app/package*.json ./
RUN npm ci --ignore-scripts --no-audit --no-fund
COPY web/app/ ./
COPY web/core/ ../core/
COPY --from=resources /work/web/app/public/ public/
COPY --from=resources /work/core/data/src/main/assets/body/ /work/core/data/src/main/assets/body/
COPY --from=resources /work/web/app/src/generated/ src/generated/
RUN npm run bundle

FROM node:26.15.1-bookworm-slim
ENV NODE_ENV=production DATA_DIR=/data
WORKDIR /work/web/server
RUN mkdir /data && chown node:node /data && chmod 700 /data
COPY --from=build /work/web/server/node_modules/ node_modules/
COPY --from=build /work/web/server/dist/ dist/
COPY --from=build /work/web/server/package.json ./
COPY --from=frontend /work/web/app/dist/ ../app/dist/
USER node
HEALTHCHECK --interval=30s --timeout=5s --start-period=5s --retries=3 \
  CMD ["node","-e","fetch('http://127.0.0.1:8080/healthz').then(r=>process.exit(r.ok?0:1)).catch(()=>process.exit(1))"]
CMD ["node", "dist/main.js"]
