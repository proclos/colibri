package com.proclos.etlcomponents.job;

import com.proclos.etl.core.util.SSLUtil.SSLModes;

public class RemoteConfig {

    private String host;
    private String port;
    private String username;
    private String password;
    private String oidcServer;
    private String clientSecret;
    private String clientId;
    private SSLModes sslMode;

    public SSLModes getSslMode() {
        return sslMode;
    }

    public void setSslMode(SSLModes sslMode) {
        this.sslMode = sslMode;
    }

    public String getHost() {
        return host;
    }

    public void setHost(String host) {
        this.host = host;
    }

    public String getPort() {
        return port;
    }

    public void setPort(String port) {
        this.port = port;
    }

    public String getUsername() {
        return username;
    }

    public void setUsername(String username) {
        this.username = username;
    }

    public String getPassword() {
        return password;
    }

    public void setPassword(String password) {
        this.password = password;
    }

    public String getOidcServer() {
        return oidcServer;
    }

    public void setOidcServer(String oidcServer) {
        this.oidcServer = oidcServer;
    }

    public String getClientSecret() {
        return clientSecret;
    }

    public void setClientSecret(String clientSecret) {
        this.clientSecret = clientSecret;
    }

    public String getClientId() {
        return clientId;
    }

    public void setClientId(String clientId) {
        this.clientId = clientId;
    }

}
