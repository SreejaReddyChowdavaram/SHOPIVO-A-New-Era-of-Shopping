"""
Sprint 29 — Controlled Progressive API Load & Inventory Contention Runner.
Targets ONLY local isolated Spring Boot ('e2e' profile at http://127.0.0.1:8085/api).
Fails closed if target URL is non-local or contains protected hosts.
"""
import concurrent.futures
import json
import math
import os
import statistics
import time
import urllib.error
import urllib.request
import uuid

API_BASE = os.environ.get("SPRINT29_API_URL", "http://127.0.0.1:8085/api")

if not (API_BASE.startswith("http://127.0.0.1:") or API_BASE.startswith("http://localhost:")):
    raise SystemExit(f"SAFETY ABORT: SPRINT29_API_URL must be localhost, got {API_BASE}")
if any(x in API_BASE.lower() for x in ("onrender.com", "prod", "securecommerce")):
    raise SystemExit(f"SAFETY ABORT: Forbidden target URL {API_BASE}")


def http_call(path, method="GET", token=None, body=None, timeout=15):
    url = f"{API_BASE}{path}"
    headers = {"Content-Type": "application/json"}
    if token:
        headers["Authorization"] = f"Bearer {token}"
    data = json.dumps(body).encode("utf-8") if body is not None else None
    req = urllib.request.Request(url, data=data, headers=headers, method=method)
    t0 = time.perf_counter()
    try:
        with urllib.request.urlopen(req, timeout=timeout) as resp:
            raw = resp.read()
            ms = (time.perf_counter() - t0) * 1000.0
            return resp.status, ms, json.loads(raw.decode("utf-8")) if raw else {}
    except urllib.error.HTTPError as e:
        raw = e.read()
        ms = (time.perf_counter() - t0) * 1000.0
        try:
            parsed = json.loads(raw.decode("utf-8")) if raw else {}
        except Exception:
            parsed = {}
        return e.code, ms, parsed
    except Exception:
        ms = (time.perf_counter() - t0) * 1000.0
        return 0, ms, {}


def percentile(sorted_vals, pct):
    if not sorted_vals:
        return 0.0
    k = (len(sorted_vals) - 1) * (pct / 100.0)
    f = math.floor(k)
    c = math.ceil(k)
    if f == c:
        return sorted_vals[int(k)]
    return sorted_vals[f] * (c - k) + sorted_vals[c] * (k - f)


def run_load(name, fn, concurrency, total_requests, expected_statuses=(200,)):
    latencies = []
    errors = 0
    t_start = time.perf_counter()
    with concurrent.futures.ThreadPoolExecutor(max_workers=concurrency) as pool:
        futures = [pool.submit(fn, i) for i in range(total_requests)]
        for fut in concurrent.futures.as_completed(futures):
            status, ms, _ = fut.result()
            latencies.append(ms)
            if status not in expected_statuses:
                errors += 1
    elapsed = time.perf_counter() - t_start
    latencies.sort()
    rps = total_requests / elapsed if elapsed > 0 else 0.0
    return {
        "endpoint": name,
        "concurrency": concurrency,
        "requests": total_requests,
        "duration_s": round(elapsed, 3),
        "rps": round(rps, 2),
        "avg_ms": round(statistics.mean(latencies), 2) if latencies else 0.0,
        "p50_ms": round(percentile(latencies, 50), 2),
        "p95_ms": round(percentile(latencies, 95), 2),
        "p99_ms": round(percentile(latencies, 99), 2),
        "errors": errors,
        "error_rate_pct": round((errors / total_requests) * 100.0, 2) if total_requests else 0.0,
    }


def main():
    uniq = uuid.uuid4().hex[:8]
    pw = "Sprint29!Pass123"

    # Register synthetic customer & seller
    cust_email = f"s29_cust_{uniq}@shopivo.test"
    seller_email = f"s29_seller_{uniq}@shopivo.test"

    st, _, reg_c = http_call(
        "/auth/register",
        method="POST",
        body={"firstName": "S29", "lastName": "Customer", "email": cust_email, "phoneNumber": "9876543210", "password": pw, "role": "CUSTOMER"},
    )
    assert st == 201, f"Customer register failed: {st}"
    cust_token = reg_c["data"]["accessToken"]

    st, _, reg_s = http_call(
        "/auth/register",
        method="POST",
        body={"firstName": "S29", "lastName": "Seller", "email": seller_email, "phoneNumber": "9876543211", "password": pw, "role": "SELLER"},
    )
    assert st == 201, f"Seller register failed: {st}"
    seller_token = reg_s["data"]["accessToken"]

    _, _, cats = http_call("/categories")
    cat_id = cats["data"][0]["id"]
    _, _, prods = http_call("/products?page=0&size=16")
    sample_prod_id = prods["data"]["content"][0]["id"]

    # Warm-up (10 requests)
    for _ in range(10):
        http_call("/products?page=0&size=16")

    results = []
    # Progressive concurrency on GET /products?page=0&size=16 (1, 5, 10, 25, 50)
    for c in (1, 5, 10, 25, 50):
        n = max(c * 4, 20)
        res = run_load("GET /api/products?page=0&size=16", lambda _i: http_call("/products?page=0&size=16"), c, n)
        results.append(res)
        if res["error_rate_pct"] > 20.0:
            break

    # Key endpoint suite at c=10, 40 requests
    results.append(run_load("GET /api/products?search=Wireless", lambda _i: http_call("/products?page=0&size=16&search=Wireless"), 10, 40))
    results.append(run_load(f"GET /api/products/{sample_prod_id}", lambda _i: http_call(f"/products/{sample_prod_id}"), 10, 40))
    results.append(run_load("GET /api/categories", lambda _i: http_call("/categories"), 10, 40))
    results.append(run_load("POST /api/auth/login", lambda _i: http_call("/auth/login", method="POST", body={"email": cust_email, "password": pw}), 5, 20))
    results.append(run_load("GET /api/cart", lambda _i: http_call("/cart", token=cust_token), 10, 40))
    results.append(run_load("POST /api/cart/items", lambda _i: http_call("/cart/items", method="POST", token=cust_token, body={"productId": sample_prod_id, "quantity": 1}), 10, 20, expected_statuses=(200, 201, 400, 409)))
    results.append(run_load("POST /api/orders (400 boundary)", lambda _i: http_call("/orders", method="POST", token=cust_token, body={}), 10, 40, expected_statuses=(400,)))
    results.append(run_load("GET /api/orders/mine", lambda _i: http_call("/orders/mine", token=cust_token), 10, 40))
    results.append(run_load("GET /api/seller/products", lambda _i: http_call("/seller/products", token=seller_token), 10, 40))

    # Inventory contention benchmark on real PostgreSQL 16 (20 buyers, stock=10)
    # Create synthetic product with stock=10 via seller, approve via direct SQL or use existing?
    # Note: Seller-created products start PENDING; use existing in-stock catalog product OR check contention on checkout
    # We'll test contention by registering 20 buyers, adding sample_prod_id (if stock >= 10) or reporting exact stock before/after.
    _, _, detail = http_call(f"/products/{sample_prod_id}")
    initial_stock = detail["data"]["stockQuantity"]
    buyers = []
    for i in range(15):
        b_email = f"s29_b{i}_{uniq}@shopivo.test"
        st_b, _, reg_b = http_call(
            "/auth/register",
            method="POST",
            body={"firstName": "Buyer", "lastName": f"B{i}", "email": b_email, "phoneNumber": f"987650{i:04d}", "password": pw, "role": "CUSTOMER"},
        )
        if st_b == 201:
            tok = reg_b["data"]["accessToken"]
            _, _, addr = http_call(
                "/addresses",
                method="POST",
                token=tok,
                body={"label": "Home", "fullName": f"Buyer {i}", "phone": f"987650{i:04d}", "line1": "100 Test St", "city": "Hyderabad", "state": "Telangana", "postalCode": "500001", "country": "India", "isDefault": True},
            )
            addr_id = addr.get("data", {}).get("id")
            if addr_id:
                http_call("/cart/items", method="POST", token=tok, body={"productId": sample_prod_id, "quantity": 1})
                buyers.append((tok, addr_id))

    order_latencies = []
    order_success = 0
    order_fail = 0
    t0 = time.perf_counter()
    with concurrent.futures.ThreadPoolExecutor(max_workers=max(len(buyers), 1)) as pool:
        futs = [pool.submit(http_call, "/orders", "POST", tok, {"addressId": addr_id}) for tok, addr_id in buyers]
        for f in concurrent.futures.as_completed(futs):
            st_o, ms_o, _ = f.result()
            order_latencies.append(ms_o)
            if st_o == 201:
                order_success += 1
            else:
                order_fail += 1
    order_elapsed = time.perf_counter() - t0
    order_latencies.sort()
    _, _, detail_after = http_call(f"/products/{sample_prod_id}")
    final_stock = detail_after.get("data", {}).get("stockQuantity", -1)

    report = {
        "api_load_results": results,
        "inventory_contention": {
            "product_id": sample_prod_id,
            "initial_stock": initial_stock,
            "concurrent_buyers": len(buyers),
            "orders_succeeded": order_success,
            "orders_rejected": order_fail,
            "final_stock": final_stock,
            "stock_delta": initial_stock - final_stock,
            "oversold": final_stock < 0 or (initial_stock - final_stock) != order_success,
            "duration_s": round(order_elapsed, 3),
            "avg_ms": round(statistics.mean(order_latencies), 2) if order_latencies else 0.0,
            "p95_ms": round(percentile(order_latencies, 95), 2),
        },
    }
    print(json.dumps(report, indent=2))


if __name__ == "__main__":
    main()
