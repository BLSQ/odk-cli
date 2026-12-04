#!/usr/bin/env -S uv run --script
# /// script
# requires-python = ">=3.10"
# dependencies = ["boto3>=1.34"]
# ///
"""Releases the native `odk_cli` binary for IASO's Docker images: built with the Dockerfile, published on S3 under a
version prefix, with its checksum.

    uv run scripts/release.py build 1.0.1     # dist/1.0.1/odk_cli-linux-amd64 and its .sha256
    uv run scripts/release.py upload 1.0.1    # s3://blsq-io/odk-cli/1.0.1/, both files (AWS credentials needed)

`upload` refuses to replace a version already published (`--force` to do it anyway), then downloads both files back
over HTTPS to check the checksum, and prints the `ODK_CLI_URL` / `ODK_CLI_SHA256` lines of IASO's Dockerfiles.
"""

import argparse
import hashlib
import pathlib
import subprocess
import sys
import urllib.error
import urllib.request

import boto3
from boto3.exceptions import S3UploadFailedError
from botocore.exceptions import ClientError, NoCredentialsError

BUCKET = "blsq-io"
REGION = "eu-west-1"
PREFIX = "odk-cli"
BINARY = "odk_cli-linux-amd64"
ROOT = pathlib.Path(__file__).resolve().parent.parent


def dist(version: str) -> pathlib.Path:
    return ROOT / "dist" / version


def public_url(version: str, name: str) -> str:
    return f"https://{BUCKET}.s3.{REGION}.amazonaws.com/{PREFIX}/{version}/{name}"


def sha256(path: pathlib.Path) -> str:
    digest = hashlib.sha256()
    with path.open("rb") as binary:
        for chunk in iter(lambda: binary.read(1 << 20), b""):
            digest.update(chunk)
    return digest.hexdigest()


def build(version: str) -> None:
    """The binary from the Dockerfile (GraalVM native image, linux/amd64), and its checksum in `sha256sum` format."""
    image = f"odk_cli:{version}"
    subprocess.run(["docker", "build", "--platform", "linux/amd64", "-t", image, str(ROOT)], check=True)
    container = subprocess.run(["docker", "create", image], check=True, capture_output=True, text=True).stdout.strip()
    target = dist(version)
    target.mkdir(parents=True, exist_ok=True)
    binary = target / BINARY
    try:
        subprocess.run(["docker", "cp", f"{container}:/usr/local/bin/odk_cli", str(binary)], check=True)
    finally:
        subprocess.run(["docker", "rm", container], check=True, capture_output=True)
    binary.chmod(0o755)
    (target / f"{BINARY}.sha256").write_text(f"{sha256(binary)}  {BINARY}\n")
    print(f"{binary} ({binary.stat().st_size} bytes), sha256 {sha256(binary)}")


def upload(version: str, profile: str | None, force: bool, dry_run: bool) -> None:
    binary = dist(version) / BINARY
    checksum_file = dist(version) / f"{BINARY}.sha256"
    if not binary.exists() or not checksum_file.exists():
        sys.exit(f"Nothing to upload in {dist(version)}: run `build {version}` first")
    checksum = checksum_file.read_text().split()[0]
    if sha256(binary) != checksum:
        sys.exit(f"{binary} doesn't match {checksum_file}: build it again")

    s3 = boto3.Session(profile_name=profile).client("s3", region_name=REGION)
    try:
        s3.head_bucket(Bucket=BUCKET)
    except NoCredentialsError:
        sys.exit(
            "No AWS credentials: log in (`aws sso login --profile ...`) and pass --profile, or set AWS_* variables"
        )
    files = [(binary, "binary/octet-stream"), (checksum_file, "text/plain")]
    for path, _ in files:
        key = f"{PREFIX}/{version}/{path.name}"
        try:
            s3.head_object(Bucket=BUCKET, Key=key)
            if not force:
                sys.exit(f"s3://{BUCKET}/{key} exists already: a published version doesn't change (--force to replace)")
        except ClientError as e:
            if e.response["Error"]["Code"] not in ("404", "NoSuchKey"):
                raise
    for path, content_type in files:
        key = f"{PREFIX}/{version}/{path.name}"
        print(f"{'[dry run] ' if dry_run else ''}{path} -> s3://{BUCKET}/{key}")
        if not dry_run:
            try:
                # public: the Docker builds download it anonymously, as the previous versions
                s3.upload_file(str(path), BUCKET, key, ExtraArgs={"ContentType": content_type, "ACL": "public-read"})
            except S3UploadFailedError as e:
                sys.exit(
                    f"Upload of {key} failed: {e} (if ACLs are disabled on the bucket, it needs a public-read policy)"
                )
    if dry_run:
        return

    # as the Docker builds will fetch it
    try:
        with urllib.request.urlopen(public_url(version, BINARY)) as response:
            downloaded = hashlib.sha256(response.read()).hexdigest()
    except urllib.error.HTTPError as e:
        sys.exit(f"Uploaded, but {public_url(version, BINARY)} answers {e.code}: not readable by the Docker builds")
    if downloaded != checksum:
        sys.exit(f"The published binary's sha256 is {downloaded}, not {checksum}")
    print("\nPublished and checked. In IASO's docker/django/Dockerfile and docker/prod/Dockerfile:")
    print(f"ARG ODK_CLI_URL={public_url(version, BINARY)}")
    print(f"ARG ODK_CLI_SHA256={checksum}")


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    commands = parser.add_subparsers(dest="command", required=True)
    build_parser = commands.add_parser("build", help="build the binary and its checksum into dist/<version>/")
    build_parser.add_argument("version")
    upload_parser = commands.add_parser("upload", help=f"publish dist/<version>/ to s3://{BUCKET}/{PREFIX}/<version>/")
    upload_parser.add_argument("version")
    upload_parser.add_argument("--profile", help="AWS profile (default: the environment's credentials)")
    upload_parser.add_argument("--force", action="store_true", help="replace a version already published")
    upload_parser.add_argument("--dry-run", action="store_true", help="check and show, upload nothing")
    args = parser.parse_args()
    if args.command == "build":
        build(args.version)
    else:
        upload(args.version, args.profile, args.force, args.dry_run)


if __name__ == "__main__":
    main()
