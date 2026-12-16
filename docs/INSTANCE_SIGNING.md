# ORCA Signed Instance Directory Guide

ORCA fetches remote instance updates **only** over `https://` and verifies a detached **ECDSA P-256 (`SHA256withECDSA`)** signature (`<url>.sig`) over the exact raw response bytes before parsing JSON or modifying `orca_config`.

## 1. Generate an Offline Key Pair (Once)

Keep the private key offline in an encrypted vault. `.gitignore` already ignores `*.pem`, `*.key`, and `*.p8`.

```bash
chmod +x tools/sign_instances.sh
./tools/sign_instances.sh genkey ~/vault/orca-instances-private.pem ./orca-instances-public.pem
```

Copy the printed Base64 SPKI string into:
`app/src/main/java/io/github/gohoski/orca/util/InstancesVerifier.java` → `DEFAULT_PUBLIC_KEY_BASE64`.

## 2. Bump `version` & Sign `instances.json`

Every published `instances.json` **must** include a monotonically increasing positive integer `version` (rollback protection rejects payloads with `version < currentVersion`):

```json
{
  "version": 2,
  "invidious": ["https://invidious.example"],
  "yt2009": [],
  "piped": ["https://pipedapi.example,https://pipedproxy.example"],
  "typetype": [],
  "ytapilegacy": ["http://45.132.96.44:2823"]
}
```

Sign the exact bytes and verify locally:

```bash
./tools/sign_instances.sh sign instances.json ~/vault/orca-instances-private.pem instances.json.sig
./tools/sign_instances.sh verify instances.json ./orca-instances-public.pem instances.json.sig
```

## 3. Publish

Commit and push `instances.json` and `instances.json.sig` (never the `.pem`/`.key` private key) to `main` so ORCA fetches:
- `https://raw.githubusercontent.com/malek-hassan-ashour/ORCA/main/instances.json`
- `https://raw.githubusercontent.com/malek-hassan-ashour/ORCA/main/instances.json.sig`
