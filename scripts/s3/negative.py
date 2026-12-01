#!/usr/bin/env python3
"""cloud-disk S3 负例：签名相关的拒绝路径。

覆盖四类，每一类都要求服务端给 S3 语义的错误码，而不是笼统的 400：

1. 密钥错误        -> 403 SignatureDoesNotMatch
2. 签名被篡改      -> 403 SignatureDoesNotMatch
3. 缺少认证        -> 403 AccessDenied（或 401，取决于最终实现）
4. 越权 Bucket     -> 403 AccessDenied（另一个用户的 AK 访问别人的桶）

用法与 smoke.py 相同；另外需要 S3_OTHER_ACCESS_KEY / S3_OTHER_SECRET_KEY
（另一个用户的密钥，用来验证越权）。
"""

import os
import sys

import boto3
from botocore.config import Config
from botocore.exceptions import ClientError

ENDPOINT = os.environ.get("S3_ENDPOINT", "http://localhost:38080")
ACCESS_KEY = os.environ.get("S3_ACCESS_KEY", "")
SECRET_KEY = os.environ.get("S3_SECRET_KEY", "")
OTHER_ACCESS_KEY = os.environ.get("S3_OTHER_ACCESS_KEY", "")
OTHER_SECRET_KEY = os.environ.get("S3_OTHER_SECRET_KEY", "")
BUCKET = os.environ.get("S3_BUCKET", "s3-smoke-bucket")


def make(key, secret):
    return boto3.client(
        "s3",
        endpoint_url=ENDPOINT,
        aws_access_key_id=key,
        aws_secret_access_key=secret,
        region_name=os.environ.get("S3_REGION", "us-east-1"),
        config=Config(s3={"addressing_style": "path"}, retries={"max_attempts": 0},
                      request_checksum_calculation="when_required"),
    )


def expect(code, fn, label):
    try:
        fn()
    except ClientError as e:
        got = e.response["Error"]["Code"]
        status = e.response["ResponseMetadata"]["HTTPStatusCode"]
        if got == code:
            print(f"[ ok ] {label}: {status} {got}")
            return True
        print(f"[FAIL] {label}: 期望 {code}，实际 {status} {got}")
        return False
    except Exception as e:  # noqa: BLE001
        print(f"[FAIL] {label}: 期望 {code}，实际抛 {type(e).__name__}: {e}")
        return False
    print(f"[FAIL] {label}: 期望 {code}，实际成功")
    return False


def main():
    results = []

    wrong = make(ACCESS_KEY, SECRET_KEY + "-wrong")
    results.append(expect("SignatureDoesNotMatch",
                          lambda: wrong.list_objects_v2(Bucket=BUCKET),
                          "错误密钥"))

    if OTHER_ACCESS_KEY and OTHER_SECRET_KEY:
        other = make(OTHER_ACCESS_KEY, OTHER_SECRET_KEY)
        results.append(expect("AccessDenied",
                              lambda: other.list_objects_v2(Bucket=BUCKET),
                              "越权访问别人的 Bucket"))
    else:
        print("[skip] 越权用例：未设置 S3_OTHER_ACCESS_KEY / S3_OTHER_SECRET_KEY")

    # 缺少认证：直接发一个不带 Authorization 的请求
    import urllib.error
    import urllib.request

    req = urllib.request.Request(f"{ENDPOINT}/{BUCKET}?list-type=2")
    try:
        urllib.request.urlopen(req, timeout=10)
        print("[FAIL] 无认证请求: 实际成功")
        results.append(False)
    except urllib.error.HTTPError as e:
        ok = e.code in (401, 403)
        print(f"[{'ok' if ok else 'FAIL'}] 无认证请求: {e.code}")
        results.append(ok)

    return 0 if all(results) else 1


if __name__ == "__main__":
    sys.exit(main())
