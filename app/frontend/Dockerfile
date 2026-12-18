FROM nginx:1.27-alpine

RUN rm /etc/nginx/conf.d/default.conf

COPY nginx.conf /etc/nginx/templates/default.conf.template
COPY index.html style.css app.js /usr/share/nginx/html/

ENV API_HOST=api

# Tell envsubst to only substitute $API_HOST — nginx's own variables
# ($host, $uri, $remote_addr) are left untouched.
ENV NGINX_ENVSUBST_FILTER=API_HOST

EXPOSE 80

HEALTHCHECK --interval=30s --timeout=5s \
    CMD wget -qO- http://localhost/health || exit 1
