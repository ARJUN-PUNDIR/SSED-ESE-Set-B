# Stage 1: Build Angular production bundle
FROM node:20-alpine AS build
WORKDIR /app
COPY package.json ./
RUN npm install
COPY angular.json tsconfig.json tsconfig.app.json ./
COPY src ./src
RUN npm run build

# Stage 2: Serve static bundle via Nginx and reverse-proxy API/metrics
FROM nginx:1.27-alpine
COPY nginx.conf /etc/nginx/conf.d/default.conf
COPY --from=build /app/dist/food-ui/browser /usr/share/nginx/html
EXPOSE 80
CMD ["nginx", "-g", "daemon off;"]
