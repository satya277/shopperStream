FROM node:22-alpine
WORKDIR /app
COPY --chown=node:node gateway.mjs .
USER node
EXPOSE 8080
HEALTHCHECK --interval=10s --timeout=3s CMD wget -qO /dev/null http://127.0.0.1:8080/healthz || exit 1
CMD ["node", "gateway.mjs"]
