FROM docker.io/eclipse-temurin:25-jdk

ENV APP_HOME=/opt/colibri/app
ENV COLIBRI_CONFIG_DIR=/opt/colibri/config
ENV COLIBRI_SSL_CONFIG_DIR=${COLIBRI_CONFIG_DIR}
ENV COLIBRI_VPN_DIR=/opt/colibri/vpn
ENV COLIBRI_FLUX_DATA_DIR=/opt/colibri/flux-data
# the subscription's driver, fetched by the entrypoint (COLIBRI_EDITION=subscription; resource/doc/deployment.md)
ENV COLIBRI_PREMIUM_DIR=/opt/colibri/premium
# JDBC drivers the administrator adds (Oracle, Db2, MaxDB, Ingres: colibri doesn't ship them; mount a directory here)
ENV COLIBRI_JDBC_DRIVERS_DIR=/opt/colibri/jdbc-drivers
ENV APP_CONFIG_FILE=/opt/colibri/config/application.properties
ENV QUARKUS_CONFIG_LOCATIONS=file:/opt/colibri/config/application.properties

# upgrade: the security updates Ubuntu has published since the base image was built. PACKAGES_AS_OF is any text: a new
# value renews this layer, the same one takes it from the build cache (our pipeline: the week).
# openvpn: the entrypoint opens a tunnel for every *.conf in COLIBRI_VPN_DIR (sources in remote networks).
ARG PACKAGES_AS_OF=
RUN echo "Packages as of ${PACKAGES_AS_OF:-this build}" && \
    apt-get update && \
    apt-get upgrade -y && \
    apt-get install -y --no-install-recommends unzip zip curl openvpn && \
    rm -rf /var/lib/apt/lists/*


WORKDIR ${APP_HOME}

COPY ./target/quarkus-app/lib/ ./lib/
COPY ./target/quarkus-app/*.jar ./
COPY ./target/quarkus-app/app/ ./app/
COPY ./target/quarkus-app/quarkus/ ./quarkus/
COPY ./src/main/docker/entrypoint.sh /entrypoint.sh
COPY ./src/main/docker/edition.sh /edition.sh
# fluxoterm: the terminal client for fluxolap's REST API, for ops inside the container
# (colibri.flux.api-port, then: fluxoterm http://127.0.0.1:<port>). Only the full build has it (profile
# flux-embedded copies it to target/docker); a public build (-Dpublic) has no embedded engine, and its fluxolap
# server container ships its own fluxoterm.
RUN --mount=type=bind,source=target,target=/mnt/target \
    if [ -f /mnt/target/docker/fluxoterm ]; then install -m 755 /mnt/target/docker/fluxoterm /usr/local/bin/fluxoterm; fi

RUN chmod +x /entrypoint.sh && \
    mkdir -p "${COLIBRI_CONFIG_DIR}" "${COLIBRI_VPN_DIR}" "${COLIBRI_FLUX_DATA_DIR}" "${COLIBRI_PREMIUM_DIR}/drivers" "${COLIBRI_JDBC_DRIVERS_DIR}"

EXPOSE 8000

ENTRYPOINT ["/entrypoint.sh"]