FROM node:26-alpine
WORKDIR /app
COPY package.json accounts.json activity.js simulate.js ./
USER node
CMD ["node", "simulate.js", "live"]
