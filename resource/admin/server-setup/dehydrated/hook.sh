#!/bin/bash
# dehydrated hook (colibri): reload nginx when a certificate was issued or renewed.
case "$1" in
  deploy_cert)
    nginx -t -q && systemctl reload nginx
    ;;
esac
exit 0
