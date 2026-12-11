# Security

## Reporting a vulnerability

Please don't open a public issue for a security problem.

Report it privately through GitHub: on this repository, open **Security**, then **Report a vulnerability**. Say what the problem is, which version of Payment it's in, which gateway it concerns if any, and how to reproduce it. Leave real order data, keys and customer details out of the report.

We'll confirm we have the report, and tell you what we find and when a fix is released.

A problem in a gateway's own SDK (Razorpay's, Juspay's) is for that vendor to fix. Tell us too, so that Payment can move to the fixed version.

## Supported versions

Fixes go into the newest release. Payment's API only grows within a major version, so an app on an older release of the same major version can move to it without changes.
