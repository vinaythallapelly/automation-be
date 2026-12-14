#!/usr/bin/env python3
"""Build automation-be/src/main/resources/api-collections/catalog.json from local Postman dumps."""
from __future__ import annotations

import json
import re
from collections import OrderedDict
from pathlib import Path

ROOT = Path("/Users/vinaythallapelly/Downloads/automation/automation-be")
OUT = ROOT / "src/main/resources/api-collections/catalog.json"
MAX_BODY = 40_000

POSTMAN = Path("/Users/vinaythallapelly/Documents/Sublime files")
COLL = POSTMAN / "postman collections"

SKIP_URL_RES = [
    re.compile(r"2c2p\.com", re.I),
    re.compile(r"emvacs", re.I),
    re.compile(r"_notificationLink"),
    re.compile(r"https:///+"),
    re.compile(r"localhost:8082/test"),
    re.compile(r"auditlog/delete-logs"),
    re.compile(r"^https://apis\.ishopchangi\.com/graphql$"),  # prod graphql; use env var instead
]
SKIP_NAME_RES = [
    re.compile(r"\bCopy\b", re.I),
]


def slug(text: str, limit: int = 72) -> str:
    value = re.sub(r"[^a-zA-Z0-9]+", "-", (text or "").strip()).strip("-").lower()
    return (value or "item")[:limit]


def url_str(url) -> str:
    if url is None:
        return ""
    if isinstance(url, str):
        return url.strip()
    if isinstance(url, dict):
        raw = url.get("raw")
        if raw:
            return str(raw).strip()
        host = url.get("host") or []
        path = url.get("path") or []
        proto = url.get("protocol") or "https"
        if isinstance(host, list):
            host = ".".join(str(h) for h in host)
        if isinstance(path, list):
            path = "/".join(str(p) for p in path)
        return f"{proto}://{host}/{path}".strip()
    return str(url).strip()


def headers_map(hlist, api_key_var: str | None = None) -> dict:
    out = {}
    for h in hlist or []:
        if not isinstance(h, dict) or h.get("disabled"):
            continue
        key = (h.get("key") or "").strip()
        if not key:
            continue
        value = str(h.get("value") or "")
        if key.lower() in {"x-api-key", "api-key", "apikey", "x-api"} and api_key_var:
            value = "{{%s}}" % api_key_var
        if key.lower() == "authorization" and re.fullmatch(r"[A-Za-z0-9_\-]{20,}", value):
            value = "{{%s}}" % (api_key_var or "apiKey")
        out[key] = value
    return out


def body_raw(req) -> str | None:
    body = (req or {}).get("body") or {}
    if not isinstance(body, dict):
        return None
    mode = body.get("mode")
    if mode == "raw" or body.get("raw"):
        raw = body.get("raw")
        return raw if raw else None
    if mode == "urlencoded":
        parts = []
        for item in body.get("urlencoded") or []:
            if item.get("disabled"):
                continue
            parts.append(f"{item.get('key','')}={item.get('value','')}")
        return "&".join(parts) if parts else None
    return None


def walk(items, folder=""):
    out = []
    for it in items or []:
        name = it.get("name") or ""
        if "item" in it and isinstance(it["item"], list) and "request" not in it:
            child = f"{folder}/{name}" if folder else name
            out.extend(walk(it["item"], child))
        elif "request" in it:
            req = it["request"]
            if not isinstance(req, dict):
                continue
            out.append({
                "folder": folder,
                "name": name,
                "method": (req.get("method") or "GET").upper(),
                "url": url_str(req.get("url")),
                "headers": req.get("header") or [],
                "body": body_raw(req),
                "description": req.get("description") if isinstance(req.get("description"), str) else "",
            })
    return out


def load_collection(path: Path):
    return json.loads(path.read_text(encoding="utf-8"))


def skip_request(name: str, url: str, folder: str = "") -> bool:
    if not url or not url.strip() or url.strip() in {"https:///", "http:///"}:
        return True
    if any(rx.search(url) for rx in SKIP_URL_RES):
        return True
    if any(rx.search(name) for rx in SKIP_NAME_RES):
        return True
    if re.search(r"\bCopy\b", folder, re.I):
        return True
    return False


def rewrite_url(url: str, mapping: list[tuple[str, str]]) -> str:
    for old, new in mapping:
        url = url.replace(old, new)
    url = re.sub(r"https?://localhost:8082", "{{trexProductBase}}", url)
    url = re.sub(r"(?<![/:])localhost:8082", "{{trexProductBase}}", url)
    url = re.sub(r"https?://localhost:8084", "{{trexOrderBase}}", url)
    url = re.sub(r"(?<![/:])localhost:8084", "{{trexOrderBase}}", url)
    url = re.sub(r"https?://localhost:8081", "{{mwLocalBase}}", url)
    url = url.replace("{{API_URL}}8080", "{{trexUserBase}}")
    url = url.replace("{{API_URL}}8081", "{{trexMerchantBase}}")
    url = url.replace("{{API_URL}}8086", "{{trexCommonsBase}}")
    url = url.replace("{{BASE_URL}}}", "{{mwBase}}")  # typo in source
    url = url.replace("{{BASE_URL}}", "{{mwBase}}")
    url = re.sub(
        r"https://[a-z0-9]+\.appsync-api\.ap-southeast-1\.amazonaws\.com/graphql",
        "{{trexGraphqlUrl}}",
        url,
        flags=re.I,
    )
    url = url.replace("https://apis-preprod.ishopchangi.com/graphql", "{{trexGraphqlUrl}}")
    url = url.replace("https://apis.ishopchangi.com/graphql", "{{trexGraphqlUrl}}")
    url = re.sub(
        r"https://api-uat\.changiairport\.com/fulfilment",
        "{{mwBase}}",
        url,
    )
    url = re.sub(
        r"https://api-prd\.changiairport\.com/fulfilment",
        "{{mwBase}}",
        url,
    )
    url = re.sub(
        r"https://api-uat\.changiairport\.com/inventory",
        "{{inventoryBase}}",
        url,
    )
    url = re.sub(
        r"https://api-prd\.changiairport\.com/inventory",
        "{{inventoryBase}}",
        url,
    )
    url = url.replace("https://atlasapi-dev.changirewards.com", "{{atlasBase}}")
    url = re.sub(r"Authorization=0c5210f4-[0-9a-f-]+", "Authorization={{mwApiKey}}", url)
    return url


def redact_body(body: str | None, extra: list[tuple[str, str]] | None = None) -> str | None:
    if not body:
        return None
    if extra:
        for old, new in extra:
            body = body.replace(old, new)
    body = body.replace("mQsk!Ww4zJbGMB7@#gM", "{{distancePassword}}")
    body = body.replace("lydia.tay@changiairport.com", "{{distanceEmail}}")
    body = re.sub(
        r"vinay\.thallapelly@yopmail\.com",
        "{{userId}}",
        body,
        flags=re.I,
    )
    if len(body) > MAX_BODY:
        return None
    return body


def make_req(collection_id: str, folder: str, name: str, method: str, url: str, headers: dict, body: str | None, description: str = "", used: set[str] | None = None):
    rid = slug(f"{collection_id}-{folder}-{name}-{method}")
    used = used if used is not None else set()
    base = rid
    n = 2
    while rid in used:
        rid = f"{base}-{n}"
        n += 1
    used.add(rid)
    path = url
    if "{{" in url:
        # keep full templated URL as path for the editor
        path = url
    req = {
        "id": rid,
        "folder": folder or "Requests",
        "name": name.strip(),
        "method": method,
        "path": path,
        "url": url,
        "headers": headers or {"Content-Type": "application/json"},
        "expected_status": 200,
    }
    if body and name == "On Vehicle for Delivery":
        body = re.sub(r",(?=\s*})", "", body)
    if body and name == "http://localhost:8082/product/generate-template" and body.startswith("["):
        _, _, payload = body.partition("\n")
        if payload.lstrip().startswith("{"):
            body = payload
    if body and body.strip():
        req["body"] = body
    if description:
        req["description"] = description
    elif body is None and method not in {"GET", "HEAD"}:
        req["description"] = "Body omitted (too large or empty in Postman). Paste the payload here and Save to write catalog.json."
    return req


def add_from_file(path: Path, collection_id: str, folder_map, url_map, api_key_var, used, seen_keys, graphql_prefer_operator=False):
    data = load_collection(path)
    requests = []
    for raw in walk(data.get("item") or []):
        name, url, folder = raw["name"], raw["url"], raw["folder"]
        if skip_request(name, url, folder):
            continue
        url = rewrite_url(url, url_map)
        method = raw["method"]
        if graphql_prefer_operator and "{{trexGraphqlUrl}}" in url:
            if "/merchant" in folder.lower() and not folder.lower().startswith("2.merchant/integrations"):
                # merchant UI graphql duplicates operator
                continue
        clean_name = re.sub(r"\s+Copy.*", "", name, flags=re.I)
        key = f"{method} {url.split('?')[0]} {clean_name}"
        if key in seen_keys:
            continue
        seen_keys.add(key)
        headers = headers_map(raw["headers"], api_key_var)
        body = redact_body(raw["body"])
        folder_name = folder_map(folder) if callable(folder_map) else (folder or "Requests")
        requests.append(make_req(collection_id, folder_name, name, method, url, headers, body, used=used))
    return requests


def occ_folder(folder: str) -> str:
    f = folder.lower()
    if "initiate" in f or "session" in f:
        return "Session"
    if "guest" in f or "anonymous" in f:
        return "Guest"
    if "register" in f:
        return "Customer"
    if "flight" in f:
        return "Flight"
    if "delivery" in f:
        return "Delivery"
    if "validate" in f:
        return "Cart"
    if "atome" in f:
        return "Payment Atome"
    if "payment" in f:
        return "Payment"
    if "order" in f:
        return "Orders"
    return folder.split("/")[-1] if folder else "OCC"


def trex_gql_folder(folder: str) -> str:
    parts = [p for p in folder.replace("3.", "").replace("4.", "").split("/") if p]
    if not parts:
        return "GraphQL"
    if "lambda" in folder.lower():
        return "Lambda / AppSync"
    if "container" in folder.lower():
        return "Container GraphQL"
    if "user" in folder.lower():
        return "User"
    if "merchant" in folder.lower():
        return "Merchant"
    if "product" in folder.lower():
        return "Product"
    if "order" in folder.lower():
        return "Order"
    return parts[-1][:40]


def trex_rest_folder(folder: str, url: str) -> str:
    if "8082" in url or "trexProductBase" in url:
        return "Product REST"
    if "8084" in url or "trexOrderBase" in url:
        return "Order REST"
    if "8080" in url or "trexUserBase" in url:
        return "User REST"
    if "8081" in url or "trexMerchantBase" in url:
        return "Merchant REST"
    if "8086" in url or "trexCommonsBase" in url:
        return "Commons REST"
    return folder.split("/")[-1] if folder else "REST"


def mw_folder(folder: str) -> str:
    f = folder.lower()
    if "status" in f:
        return "Status logs"
    if "search" in f:
        return "Search"
    if "wms" in f:
        return "WMS updates"
    if "ninja" in f or "/nv" in f:
        return "Ninja Van"
    if "depex" in f or "dpex" in f:
        return "DPEX"
    if "detrack" in f:
        return "Detrack"
    if "qxpress" in f:
        return "Qxpress"
    if "sync" in f:
        return "Sync"
    if "local" in f:
        return "Local MW"
    if "cmn" in f:
        return "Common"
    return folder.split("/")[-1] if folder else "Fulfilment"


used: set[str] = set()
collections = []

# --- Hub ---
hub_reqs = []
for folder, name, method, path, body, desc in [
    ("Auth", "Login", "POST", "/api/auth/login", json.dumps({"email": "ui@local.test", "password": "Passw0rd!"}, indent=2), "Hub JWT. Register first if needed."),
    ("Auth", "Register", "POST", "/api/auth/register", json.dumps({"name": "BCRS UI", "email": "ui@local.test", "password": "Passw0rd!", "role": "ADMIN"}, indent=2), ""),
    ("Catalog", "List actions", "GET", "/api/actions", None, ""),
    ("Catalog", "List suites", "GET", "/api/test-suites", None, ""),
    ("Runs", "List runs", "GET", "/api/runs", None, ""),
    ("Commerce", "OCC targets", "GET", "/api/commerce/targets", None, ""),
    ("System", "Environments", "GET", "/api/system/environments", None, ""),
]:
    hub_reqs.append(make_req("hub", folder, name, method, path, {"Content-Type": "application/json"}, body, desc, used))
collections.append({
    "id": "hub",
    "name": "Hub",
    "description": "This automation hub (8083). Relative paths, sent with the UI JWT.",
    "base_url": "",
    "kind": "hub",
    "environment_id": "uat",
    "requests": hub_reqs,
})

# --- OCC ---
occ_seen = set()
occ_reqs = []
occ_files = [
    COLL / "UAT Quick for Register user.postman_collection.json",
    COLL / "Local quick place order.postman_collection.json",
    COLL / "Search with multiple users.postman_collection.json",
]
occ_map = [
    ("{{url}}", "{{occWs}}"),
    ("{{baseurl}}", "{{occBase}}"),
]
for path in occ_files:
    data = load_collection(path)
    for raw in walk(data.get("item") or []):
        url = rewrite_url(raw["url"], occ_map)
        if skip_request(raw["name"], raw["url"], raw["folder"]):
            continue
        method = raw["method"]
        url = url.replace("vinay.thallapelly@yopmail.com", "{{userId}}")
        url = url.replace("client_secret=S3cret@2019", "client_secret={{ocidClientSecret}}")
        url = re.sub(r"codes=offer_[0-9]+", "codes={{offerIds}}", url)
        key = f"{method} {url.split('?')[0]}"
        if key in occ_seen:
            continue
        occ_seen.add(key)
        headers = headers_map(raw["headers"])
        if method != "GET":
            headers.setdefault("Content-Type", "application/json")
        headers.setdefault("Authorization", "Bearer {{access_token}}")
        body = redact_body(raw["body"])
        name = re.sub(r"^\d+(\.\d+)*-?", "", raw["name"]).strip()
        name = re.sub(r"^CC-", "", name)
        occ_reqs.append(make_req("occ", occ_folder(raw["folder"]), name or raw["name"], method, url, headers, body, used=used))

# defaultauthorizationserver token used by hub UAT
occ_reqs.insert(1, make_req(
    "occ", "Session", "Access token (defaultauthorizationserver)", "POST",
    "{{occBase}}/defaultauthorizationserver/oauth/token?client_id={{client_id}}&client_secret={{client_secret}}&grant_type=client_credentials",
    {"Content-Type": "application/x-www-form-urlencoded"},
    None,
    "UAT/SIT SAP OCC token URL used by this hub.",
    used,
))
occ_reqs.append(make_req(
    "occ", "Catalog", "TREX shop configuration", "GET",
    "{{occWs}}/cag/trex/shopConfiguration",
    {"Authorization": "Bearer {{access_token}}", "Accept": "application/json"},
    None,
    "Hybris TREX shop config (from Trex Integrations collection).",
    used,
))
collections.append({
    "id": "occ",
    "name": "OCC / iShop",
    "description": "Hybris OCC from Local + UAT Quick place-order collections. 2C2P bank/ACS pages omitted. {{occBase}} / {{occWs}} come from the selected environment.",
    "base_url": "{{occWs}}",
    "kind": "proxy",
    "environment_id": "uat",
    "requests": occ_reqs,
})

# --- Hybris middleware OCC ---
mw_hybris = []
seen = set()
data = load_collection(COLL / "Middleware.postman_collection.json")
for raw in walk(data.get("item") or []):
    url = rewrite_url(raw["url"], [("{{url}}", "{{occWs}}"), ("{{baseurl}}", "{{occBase}}")])
    if skip_request(raw["name"], raw["url"]):
        continue
    key = raw["method"] + " " + url
    if key in seen:
        continue
    seen.add(key)
    headers = headers_map(raw["headers"])
    headers.setdefault("Authorization", "Bearer {{access_token}}")
    headers.setdefault("Content-Type", "application/json")
    body = redact_body(raw["body"])
    mw_hybris.append(make_req("hybris-mw", "Middleware", raw["name"], raw["method"], url, headers, body, used=used))
collections.append({
    "id": "hybris-mw",
    "name": "Hybris middleware (OCC)",
    "description": "createmiraklorder, cancel, revise, fulfilment, courier, confirm — OCC middleware folder.",
    "base_url": "{{occWs}}",
    "kind": "proxy",
    "environment_id": "uat",
    "requests": mw_hybris,
})

# --- Fluent / MW fulfilment ---
fluent = []
seen = set()
data = load_collection(POSTMAN / "MW.postman_collection 1.json")
for raw in walk(data.get("item") or []):
    url = rewrite_url(raw["url"], [("{{URL}}", "{{mwBase}}")])
    if skip_request(raw["name"], raw["url"], raw["folder"]):
        continue
    if raw["url"].strip() == "":
        continue
    key = f"{raw['method']} {url.split('?')[0]} {raw['name']}"
    if key in seen:
        continue
    seen.add(key)
    headers = headers_map(raw["headers"], "mwApiKey")
    headers.setdefault("Authorization", "{{mwApiKey}}")
    body = redact_body(raw["body"])
    fluent.append(make_req("fluent-mw", mw_folder(raw["folder"]), raw["name"], raw["method"], url, headers, body, used=used))
# inventory from WMS collections
for extra_name, extra_url in [
    ("Inventory re-sync", "{{inventoryBase}}/v1/re-sync?productref={{productCode}}"),
]:
    fluent.append(make_req("fluent-mw", "Inventory", extra_name, "GET", extra_url, {"Authorization": "{{mwApiKey}}"}, None, used=used))
collections.append({
    "id": "fluent-mw",
    "name": "Fluent / fulfilment MW",
    "description": "UAT fulfilment search logs, WMS status updates, courier webhooks. Prod delete-logs and empty URLs omitted. Set {{mwApiKey}}.",
    "base_url": "{{mwBase}}",
    "kind": "proxy",
    "environment_id": "uat",
    "requests": fluent,
})

# --- TREX GraphQL ---
trex_gql = []
seen = set()
data = load_collection(POSTMAN / "TREX_API'S_COLLECTION.postman_collection.json")
for raw in walk(data.get("item") or []):
    url = rewrite_url(raw["url"], [("{{url}}", "{{trexGraphqlUrl}}"), ("{{uat_url}}", "{{trexGraphqlUrl}}")])
    if skip_request(raw["name"], raw["url"], raw["folder"]):
        continue
    if "{{trexGraphqlUrl}}" not in url and "graphql" not in url.lower():
        continue
    if "/merchant" in raw["folder"].lower() and "integrations" not in raw["folder"].lower():
        continue
    name = re.sub(r"^\d+(\.\d+)*\s+", "", raw["name"]).strip()
    key = name.lower()
    if key in seen:
        continue
    seen.add(key)
    headers = headers_map(raw["headers"], "trexApiKey")
    headers["Content-Type"] = "application/json"
    headers["x-api-key"] = "{{trexApiKey}}"
    body = redact_body(raw["body"])
    if body is None and raw["body"] and len(raw["body"]) > MAX_BODY:
        continue  # skip giant migration/upload blobs
    if not body:
        continue
    trex_gql.append(make_req("trex-gql", trex_gql_folder(raw["folder"]), name, raw["method"], "{{trexGraphqlUrl}}", headers, body, used=used))
collections.append({
    "id": "trex-gql",
    "name": "TREX GraphQL",
    "description": "Deduped AppSync operations from TREX_API'S_COLLECTION (operator, not merchant clones). Giant migration/XLS bodies omitted. UAT URL + x-api-key from environment.",
    "base_url": "{{trexGraphqlUrl}}",
    "kind": "proxy",
    "environment_id": "uat",
    "requests": trex_gql,
})

# --- TREX REST ---
trex_rest = []
seen = set()
for raw in walk(data.get("item") or []):
    url = rewrite_url(raw["url"], [])
    if skip_request(raw["name"], raw["url"], raw["folder"]):
        continue
    if "{{trexGraphqlUrl}}" in url or url.endswith("/graphql"):
        continue
    if not any(x in url for x in ["trexProductBase", "trexOrderBase", "trexUserBase", "trexMerchantBase", "trexCommonsBase", "localhost:808"]):
        continue
    name = re.sub(r"^\d+(\.\d+)*\s+", "", raw["name"]).strip()
    key = f"{raw['method']} {url.split('?')[0]}"
    if key in seen:
        continue
    seen.add(key)
    headers = headers_map(raw["headers"], "trexApiKey")
    body = redact_body(raw["body"])
    trex_rest.append(make_req("trex-rest", trex_rest_folder(raw["folder"], url), name, raw["method"], url, headers, body, used=used))
collections.append({
    "id": "trex-rest",
    "name": "TREX REST (local services)",
    "description": "Container APIs from the TREX collection (ports 8080/8081/8082/8084/8086). Point {{trexProductBase}} etc. at UAT if you are not on local TREX.",
    "base_url": "{{trexProductBase}}",
    "kind": "proxy",
    "environment_id": "local",
    "requests": trex_rest,
})

# --- TREX integrations (Hybris + GraphQL named ops) ---
integ = []
seen = set()
data = load_collection(POSTMAN / "Trex Integrations Collection.json")
for raw in walk(data.get("item") or []):
    url = rewrite_url(raw["url"], [
        ("{{TREX_URL}}", "{{trexGraphqlUrl}}"),
        ("{{url}}", "{{occWs}}"),
        ("{{baseurl}}", "{{occBase}}"),
    ])
    if skip_request(raw["name"], raw["url"], raw["folder"]):
        continue
    if "generate-template" in url and "localhost:8082" in raw["url"]:
        url = rewrite_url(raw["url"], [])
    name = raw["name"].replace(" Copy", "").strip()
    key = name.lower()
    if key in seen:
        continue
    seen.add(key)
    headers = headers_map(raw["headers"], "trexApiKey")
    if "{{trexGraphqlUrl}}" in url:
        headers["x-api-key"] = "{{trexApiKey}}"
        headers["Content-Type"] = "application/json"
    body = redact_body(raw["body"])
    if body is None and raw["body"] and len(raw["body"]) > MAX_BODY:
        continue
    folder = "OCC" if "{{occ" in url else "Integrations GraphQL"
    integ.append(make_req("trex-int", folder, name, raw["method"], url, headers, body, used=used))
collections.append({
    "id": "trex-int",
    "name": "TREX integrations",
    "description": "Named create/accept/refund/tracking GraphQL plus OCC shopConfiguration. Huge ECSKU/catalog CSV dumps omitted.",
    "base_url": "{{trexGraphqlUrl}}",
    "kind": "proxy",
    "environment_id": "uat",
    "requests": integ,
})

# --- Atlas / SkyTrax ---
atlas = []
data = load_collection(Path("/Users/vinaythallapelly/Downloads/SKYTRAX.postman_collection.json"))
for raw in walk(data.get("item") or []):
    url = rewrite_url(raw["url"], [])
    headers = headers_map(raw["headers"], "atlasApiKey")
    headers["x-api-key"] = "{{atlasApiKey}}"
    headers["Content-Type"] = "application/json"
    body = redact_body(raw["body"])
    atlas.append(make_req("atlas", "SkyTrax", raw["name"], raw["method"], url, headers, body, "Atlas e-voucher API (SKYTRAX collection).", used))
collections.append({
    "id": "atlas",
    "name": "Atlas / SkyTrax",
    "description": "Changi Rewards Atlas: available rewards, redeem, void. Set {{atlasApiKey}} and {{memberId}} / card_no in the body.",
    "base_url": "{{atlasBase}}",
    "kind": "proxy",
    "environment_id": "uat",
    "requests": atlas,
})

# --- Distance ODD ---
distance = []
data = load_collection(COLL / "Distance-ODD.postman_collection.json")
for raw in walk(data.get("item") or []):
    url = rewrite_url(raw["url"], [("{{urldistance}}", "{{distanceBase}}")])
    headers = headers_map(raw["headers"])
    if "getToken" in url:
        headers["Content-Type"] = "application/json"
        body = json.dumps({"email": "{{distanceEmail}}", "password": "{{distancePassword}}"}, indent=2)
        desc = "OneMap/ODD token. Password is a catalog variable, not stored from the original collection."
    else:
        headers.setdefault("Authorization", "Bearer {{distanceToken}}")
        body = None
        desc = raw["name"]
    distance.append(make_req("distance", "ODD", raw["name"], raw["method"], url, headers, body, desc, used))
collections.append({
    "id": "distance",
    "name": "Distance ODD",
    "description": "Token + geocode + route distance. Set {{distanceBase}}.",
    "base_url": "{{distanceBase}}",
    "kind": "proxy",
    "environment_id": "uat",
    "requests": distance,
})

environments = [
    {
        "id": "local",
        "name": "Local Hybris",
        "variables": {
            "occBase": "https://localhost:9002",
            "occWs": "https://localhost:9002/cagcommercewebservices/v2",
            "client_id": "cag_trusted_client",
            "client_secret": "{{client_secret}}",
            "userId": "{{userId}}",
            "_encodedUid": "{{userId}}",
            "_cartId": "{{cartId}}",
            "access_token": "{{token}}",
            "offerIds": "offer_2251",
            "checkoutType": "ARRIVAL",
            "mwBase": "https://api-uat.changiairport.com/fulfilment",
            "inventoryBase": "https://api-uat.changiairport.com/inventory",
            "trexGraphqlUrl": "https://sxmnyr5uybacpo7ltlzzrjpjxy.appsync-api.ap-southeast-1.amazonaws.com/graphql",
            "trexProductBase": "http://localhost:8082",
            "trexOrderBase": "http://localhost:8084",
            "trexUserBase": "http://localhost:8080",
            "trexMerchantBase": "http://localhost:8081",
            "trexCommonsBase": "http://localhost:8086",
            "mwLocalBase": "http://localhost:8081",
            "atlasBase": "https://atlasapi-dev.changirewards.com",
            "distanceBase": "{{distanceBase}}",
        },
    },
    {
        "id": "uat",
        "name": "UAT",
        "variables": {
            "occBase": "https://api-sap-uat.ishopchangi.com",
            "occWs": "https://api-sap-uat.ishopchangi.com/cagcommercewebservices/v2",
            "client_id": "cag_trusted_client",
            "client_secret": "{{client_secret}}",
            "userId": "{{userId}}",
            "_encodedUid": "{{userId}}",
            "_cartId": "{{cartId}}",
            "access_token": "{{token}}",
            "offerIds": "offer_23136",
            "checkoutType": "ARRIVAL",
            "mwBase": "https://api-uat.changiairport.com/fulfilment",
            "inventoryBase": "https://api-uat.changiairport.com/inventory",
            "trexGraphqlUrl": "https://sxmnyr5uybacpo7ltlzzrjpjxy.appsync-api.ap-southeast-1.amazonaws.com/graphql",
            "trexProductBase": "http://localhost:8082",
            "trexOrderBase": "http://localhost:8084",
            "trexUserBase": "http://localhost:8080",
            "trexMerchantBase": "http://localhost:8081",
            "trexCommonsBase": "http://localhost:8086",
            "mwLocalBase": "http://localhost:8081",
            "atlasBase": "https://atlasapi-dev.changirewards.com",
            "miraklBase": "https://sb-uat-ishopchangi.mirakl.net",
            "distanceBase": "{{distanceBase}}",
        },
    },
    {
        "id": "sit",
        "name": "SIT / DEV",
        "variables": {
            "occBase": "https://api-sap-dev.ishopchangi.com",
            "occWs": "https://api-sap-dev.ishopchangi.com/cagcommercewebservices/v2",
            "client_id": "cag_trusted_client",
            "client_secret": "{{client_secret}}",
            "userId": "{{userId}}",
            "_encodedUid": "{{userId}}",
            "_cartId": "{{cartId}}",
            "access_token": "{{token}}",
            "offerIds": "offer_37002",
            "checkoutType": "ARRIVAL",
            "mwBase": "https://api-dev.changiairport.com/fulfilment",
            "inventoryBase": "https://api-dev.changiairport.com/inventory",
            "trexGraphqlUrl": "https://mfwku3q6ufeutpu7hw3c6snsiq.appsync-api.ap-southeast-1.amazonaws.com/graphql",
            "trexProductBase": "http://localhost:8082",
            "trexOrderBase": "http://localhost:8084",
            "atlasBase": "https://atlasapi-dev.changirewards.com",
        },
    },
]

catalog = {
    "version": 1,
    "source": "Consolidated from local Postman (OCC, MW, TREX, Atlas/SkyTrax, Distance). Invalid/bank/copy/prod-destructive/huge-blob requests dropped. Secrets replaced with {{variables}}.",
    "environments": environments,
    "collections": collections,
}

OUT.parent.mkdir(parents=True, exist_ok=True)
OUT.write_text(json.dumps(catalog, indent=2, ensure_ascii=False) + "\n", encoding="utf-8")

print("Wrote", OUT)
print("size_mb", round(OUT.stat().st_size / 1024 / 1024, 2))
for c in collections:
    print(f"  {c['id']:12s} {len(c['requests']):4d}  {c['name']}")
print("total requests", sum(len(c["requests"]) for c in collections))