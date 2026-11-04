油价查看 release signing keystore
- youjia-release.jks (PKCS12, alias "youjia", RSA 2048, valid 100 years)
- Passwords are in keystore.properties (storePassword == keyPassword).
KEEP BOTH FILES. Every future version must be signed with this same key,
otherwise Android will refuse to install it over the existing app.
