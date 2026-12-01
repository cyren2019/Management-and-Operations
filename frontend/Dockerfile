FROM node:22-alpine
WORKDIR /app

COPY package.json package-lock.json ./
RUN npm ci --no-fund --no-audit

COPY . .

EXPOSE 8089
CMD ["npm", "run", "dev", "--", "--host", "0.0.0.0", "--port", "8089", "--strictPort"]
