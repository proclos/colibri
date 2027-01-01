# colibri: certificates in /etc/dehydrated/certs/<domain>/,
# HTTP-01 challenges served by nginx from /var/www/dehydrated, nginx reloaded by the hook after a new certificate.
BASEDIR=/etc/dehydrated
WELLKNOWN=/var/www/dehydrated
DOMAINS_TXT=/etc/dehydrated/domains.txt
HOOK=/etc/dehydrated/hook.sh
KEY_ALGO=rsa
