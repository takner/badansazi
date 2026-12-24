FROM node:26.15.1-bookworm-slim AS build
WORKDIR /work/web/server
COPY web/server/package*.json ./
RUN npm ci --ignore-scripts --no-fund --no-audit
COPY core/data/schemas/tech.levian.body.data.GymDatabase/6.json /work/core/data/schemas/tech.levian.body.data.GymDatabase/6.json
COPY web/server/tsconfig.json web/server/schema.mjs ./
COPY web/server/src/ src/
RUN npm run build && npm prune --omit=dev --ignore-scripts --no-audit --no-fund

FROM node:26.15.1-bookworm-slim AS frontend
WORKDIR /work
# The context includes the prebuilt Kotlin/JS output alongside the optional app.
COPY web/ web/
RUN if [ -f web/app/package.json ]; then \
      cd web/app && npm ci --ignore-scripts --no-audit --no-fund && npm run build && test -s dist/index.html; \
    else mkdir -p web/app/dist && cp web/server/placeholder/index.html web/app/dist/; fi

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
