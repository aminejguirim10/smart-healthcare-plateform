FROM node:22-alpine
WORKDIR /app
COPY package.json ./
RUN npm install --omit=dev
COPY simulator.js telemetrie.proto ./
ENV GRPC_TARGET=grpc-telemetrie:9090
CMD ["node", "simulator.js"]
