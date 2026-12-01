#!/usr/bin/env python3
"""cloud-disk S3 冒烟：用 boto3 走完机器客户端会用的每一类操作。

前置：
    uv venv .venv-s3 && uv pip install --python .venv-s3/bin/python boto3
    docker compose up -d mysql mysql-slave mysql-replication-init \\
        redis-7000 redis-7001 redis-7002 redis-7003 redis-7004 redis-7005 \\
        redis-cluster-init rabbitmq minio nacos gateway object-storage object-metadata

用法：
    S3_ENDPOINT=http://localhost:38080 \\
    S3_ACCESS_KEY=... S3_SECRET_KEY=... \\
    .venv-s3/bin/python scripts/s3/smoke.py

每一步单独打印，失败即停并返回非 0，方便对着日志看是哪一个 S3 语义没对上。
"""

import os
import sys

import boto3
from botocore.config import Config
from botocore.exceptions import ClientError

ENDPOINT = os.environ.get("S3_ENDPOINT", "http://localhost:38080")
ACCESS_KEY = os.environ.get("S3_ACCESS_KEY", "")
SECRET_KEY = os.environ.get("S3_SECRET_KEY", "")
BUCKET = os.environ.get("S3_BUCKET", "s3-smoke-bucket")
REGION = os.environ.get("S3_REGION", "us-east-1")


def client():
    return boto3.client(
        "s3",
        endpoint_url=ENDPOINT,
        aws_access_key_id=ACCESS_KEY,
        aws_secret_access_key=SECRET_KEY,
        region_name=REGION,
        config=Config(
            s3={"addressing_style": "path"},
            retries={"max_attempts": 2},
            # aws-cli v2 默认会加 streaming trailer，服务端初版不支持
            request_checksum_calculation="when_required",
        ),
    )


def step(name):
    def wrap(fn):
        def run(s3):
            try:
                fn(s3)
            except Exception as e:  # noqa: BLE001 - 冒烟脚本要打印原始错误
                print(f"[FAIL] {name}: {type(e).__name__}: {e}")
                raise
            print(f"[ ok ] {name}")

        return run

    return wrap


@step("create_bucket")
def create_bucket(s3):
    try:
        s3.create_bucket(Bucket=BUCKET)
    except ClientError as e:
        if e.response["Error"]["Code"] not in ("BucketAlreadyOwnedByYou", "BucketAlreadyExists"):
            raise


@step("head_bucket")
def head_bucket(s3):
    s3.head_bucket(Bucket=BUCKET)


@step("put_object")
def put_object(s3):
    s3.put_object(Bucket=BUCKET, Key="hello.txt", Body=b"hello sigv4", ContentType="text/plain")


@step("head_object")
def head_object(s3):
    r = s3.head_object(Bucket=BUCKET, Key="hello.txt")
    assert r["ContentLength"] == len(b"hello sigv4"), r


@step("get_object")
def get_object(s3):
    body = s3.get_object(Bucket=BUCKET, Key="hello.txt")["Body"].read()
    assert body == b"hello sigv4", body


@step("list_objects_v2")
def list_objects_v2(s3):
    # 索引由 outbox 消费异步补齐，刚上传完可能还没出现；重试几秒是正常的
    import time

    keys = []
    for _ in range(20):
        r = s3.list_objects_v2(Bucket=BUCKET, Prefix="hello")
        keys = [o["Key"] for o in r.get("Contents", [])]
        if "hello.txt" in keys:
            return
        time.sleep(0.5)
    raise AssertionError(f"hello.txt 未出现在列表里: {keys}")


@step("copy_object")
def copy_object(s3):
    s3.copy_object(Bucket=BUCKET, Key="copy.txt",
                   CopySource={"Bucket": BUCKET, "Key": "hello.txt"})
    body = s3.get_object(Bucket=BUCKET, Key="copy.txt")["Body"].read()
    assert body == b"hello sigv4", body


@step("multipart_upload")
def multipart_upload(s3):
    up = s3.create_multipart_upload(Bucket=BUCKET, Key="big.bin")
    uid = up["UploadId"]
    part_size = 5 * 1024 * 1024
    parts = []
    try:
        for i in range(2):
            data = b"x" * part_size
            r = s3.upload_part(Bucket=BUCKET, Key="big.bin", UploadId=uid,
                               PartNumber=i + 1, Body=data)
            parts.append({"ETag": r["ETag"], "PartNumber": i + 1})
        s3.complete_multipart_upload(Bucket=BUCKET, Key="big.bin", UploadId=uid,
                                     MultipartUpload={"Parts": parts})
        head = s3.head_object(Bucket=BUCKET, Key="big.bin")
        assert head["ContentLength"] == 2 * part_size, head
    except Exception:
        s3.abort_multipart_upload(Bucket=BUCKET, Key="big.bin", UploadId=uid)
        raise


@step("delete_object")
def delete_object(s3):
    s3.delete_object(Bucket=BUCKET, Key="copy.txt")
    left = s3.list_objects_v2(Bucket=BUCKET, Prefix="copy")
    assert left.get("KeyCount", 0) == 0, left


def main():
    if not ACCESS_KEY or not SECRET_KEY:
        print("需要设置 S3_ACCESS_KEY / S3_SECRET_KEY", file=sys.stderr)
        return 2

    s3 = client()
    print(f"endpoint={ENDPOINT} bucket={BUCKET} region={REGION}")
    for fn in (create_bucket, head_bucket, put_object, head_object, get_object,
               list_objects_v2, copy_object, multipart_upload, delete_object):
        fn(s3)
    print("全部通过")
    return 0


if __name__ == "__main__":
    sys.exit(main())
