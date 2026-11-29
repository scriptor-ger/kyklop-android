# Security Policy

## Supported Versions

Security fixes are made for the latest release only. Please make sure you are using the current
version before reporting an issue.

## Reporting a Vulnerability

Please do **not** report security vulnerabilities in public issues.

Use GitHub's private vulnerability reporting instead: open the **Security** tab of this repository
and choose **Report a vulnerability**. Please include:

- a description of the issue and its possible impact,
- steps to reproduce it, ideally with the app version and the Valetudo version involved,
- any suggestion for a fix, if you have one.

Kyklop is maintained in spare time, so there is no guaranteed response time. Reports are read
and answered as soon as possible, and fixes are released with the next app version.

## Scope

This policy covers the Kyklop Android app in this repository. Vulnerabilities in Valetudo itself
or in the robot firmware should be reported to the [Valetudo project](https://github.com/Hypfer/Valetudo).

Kyklop communicates only with robots on the local network and does not operate any servers. The
robot password is stored encrypted with a key in the Android Keystore and is excluded from backups.
