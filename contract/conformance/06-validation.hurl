# Malformed input gets the contract's error shape

# Not JSON
POST {{base}}/finsim/v1/payments
Idempotency-Key: {{run}}-key-06a
Content-Type: application/json
```
{ this is not json
```
HTTP 400
[Asserts]
jsonpath "$.code" == "INVALID_REQUEST"

# provenance must be SYNTHETIC
POST {{base}}/finsim/v1/payments
Idempotency-Key: {{run}}-key-06b
Content-Type: application/json
{
  "transactionId": "{{run}}-06b",
  "direction": "DEBIT",
  "accountReference": "ACC-1",
  "money": { "amount": "1.00", "currency": "USD" },
  "reference": "CONFORMANCE",
  "provenance": "REAL"
}
HTTP 400
[Asserts]
jsonpath "$.code" == "INVALID_REQUEST"

# Amount must be a decimal string
POST {{base}}/finsim/v1/payments
Idempotency-Key: {{run}}-key-06c
Content-Type: application/json
{
  "transactionId": "{{run}}-06c",
  "direction": "DEBIT",
  "accountReference": "ACC-1",
  "money": { "amount": "ten dollars", "currency": "USD" },
  "reference": "CONFORMANCE",
  "provenance": "SYNTHETIC"
}
HTTP 400
[Asserts]
jsonpath "$.code" == "INVALID_REQUEST"

# Unknown direction
POST {{base}}/finsim/v1/payments
Idempotency-Key: {{run}}-key-06d
Content-Type: application/json
{
  "transactionId": "{{run}}-06d",
  "direction": "SIDEWAYS",
  "accountReference": "ACC-1",
  "money": { "amount": "1.00", "currency": "USD" },
  "reference": "CONFORMANCE",
  "provenance": "SYNTHETIC"
}
HTTP 400
[Asserts]
jsonpath "$.code" == "INVALID_REQUEST"

# reversalOf is only valid on a CREDIT
POST {{base}}/finsim/v1/payments
Idempotency-Key: {{run}}-key-06e
Content-Type: application/json
{
  "transactionId": "{{run}}-06e",
  "direction": "DEBIT",
  "accountReference": "ACC-1",
  "money": { "amount": "1.00", "currency": "USD" },
  "reference": "CONFORMANCE",
  "reversalOf": "{{run}}-02a",
  "provenance": "SYNTHETIC"
}
HTTP 400
[Asserts]
jsonpath "$.code" == "INVALID_REQUEST"

# Status query needs a valid leg parameter
GET {{base}}/finsim/v1/payments/{{run}}-06f
HTTP 400
[Asserts]
jsonpath "$.code" == "INVALID_REQUEST"

GET {{base}}/finsim/v1/payments/{{run}}-06f?leg=SIDEWAYS
HTTP 400
[Asserts]
jsonpath "$.code" == "INVALID_REQUEST"

# Completed legs omit nullable reasonCode
POST {{base}}/finsim/v1/payments
Idempotency-Key: {{run}}-key-06g
Content-Type: application/json
{
  "transactionId": "{{run}}-06g",
  "direction": "CREDIT",
  "accountReference": "ACC-2",
  "money": { "amount": "1.00", "currency": "USD" },
  "reference": "CONFORMANCE",
  "provenance": "SYNTHETIC"
}
HTTP 201
[Asserts]
jsonpath "$.status" == "COMPLETED"
jsonpath "$.reasonCode" not exists

# Unknown fields are rejected
POST {{base}}/finsim/v1/payments
Idempotency-Key: {{run}}-key-06h
Content-Type: application/json
{
  "transactionId": "{{run}}-06h",
  "direction": "DEBIT",
  "accountReference": "ACC-1",
  "money": { "amount": "1.00", "currency": "USD" },
  "reference": "CONFORMANCE",
  "provenance": "SYNTHETIC",
  "unexpected": true
}
HTTP 400
[Asserts]
jsonpath "$.code" == "INVALID_REQUEST"

# A JSON number is not a decimal string
POST {{base}}/finsim/v1/payments
Idempotency-Key: {{run}}-key-06i
Content-Type: application/json
{
  "transactionId": "{{run}}-06i",
  "direction": "DEBIT",
  "accountReference": "ACC-1",
  "money": { "amount": 1.00, "currency": "USD" },
  "reference": "CONFORMANCE",
  "provenance": "SYNTHETIC"
}
HTTP 400
[Asserts]
jsonpath "$.code" == "INVALID_REQUEST"

# A known route with an unsupported method returns 405
DELETE {{base}}/finsim/v1/payments
HTTP 405
[Asserts]
jsonpath "$.code" == "INVALID_REQUEST"

# Unsupported media types return the shared JSON error shape
POST {{base}}/finsim/v1/payments
Idempotency-Key: {{run}}-key-06m
Content-Type: text/plain
{}
HTTP 415
[Asserts]
jsonpath "$.code" == "UNSUPPORTED_MEDIA_TYPE"

# Duplicate transactionId and direction are rejected
POST {{base}}/finsim/v1/payments
Idempotency-Key: {{run}}-key-06j
Content-Type: application/json
{
  "transactionId": "{{run}}-06j",
  "direction": "CREDIT",
  "accountReference": "ACC-2",
  "money": { "amount": "1.00", "currency": "USD" },
  "reference": "CONFORMANCE",
  "provenance": "SYNTHETIC"
}
HTTP 201

POST {{base}}/finsim/v1/payments
Idempotency-Key: {{run}}-key-06k
Content-Type: application/json
{
  "transactionId": "{{run}}-06j",
  "direction": "CREDIT",
  "accountReference": "ACC-2",
  "money": { "amount": "1.00", "currency": "USD" },
  "reference": "CONFORMANCE",
  "provenance": "SYNTHETIC"
}
HTTP 422
[Asserts]
jsonpath "$.code" == "DUPL"
