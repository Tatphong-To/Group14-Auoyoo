import requests

url = "https://prodbackadvice.advice.in.th/api/v1.0.0/product/get"

headers = {
    "User-Agent": "Mozilla/5.0",
    "Content-Type": "application/json"
}

payload = {
    "category": "notebooks",
    "category_sub": "",
    "product": "",
    "keyword": "",
    "take": 20,
    "skip": 0,
    "refSearch": "",
    "page": "product",
    "addView": False,
    "arr_filter_brand": [],
    "arr_filter_cate": [],
    "arr_filter_ict": [],
    "arr_filter_price_ict": []
}

response = requests.post(url, headers=headers, json=payload)

print(response.status_code)
print(response.text[:500])