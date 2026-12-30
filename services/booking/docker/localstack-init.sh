#!/bin/sh
set -e
BUCKET="${S3_TICKETS_BUCKET:-tatkal-tickets}"
awslocal s3 mb "s3://${BUCKET}" 2>/dev/null || true
echo "LocalStack S3 bucket ready: ${BUCKET}"
