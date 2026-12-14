# CouponTracker

CouponTracker is an Android app for turning coupon screenshots into offers you can find again in your Vault.

The current Android workflow is under development on [`codex/gallery-harness-flow`](https://github.com/chetank2/coupontracker/tree/codex/gallery-harness-flow). Follow [pull request #185](https://github.com/chetank2/coupontracker/pull/185) for changes. The default branch, `main`, contains an older implementation.

## From screenshot to Vault

1. Upload a coupon screenshot from your gallery. Check the preview to make sure you selected the right image.
2. Open **In queue** to see screenshots being processed alongside coupons waiting for review.
3. Compare each suggestion with the screenshot. Edit the store, description, expiry date and redeem code as needed.
4. If the app asks you to confirm a code, make that decision inline during review.
5. Save the coupon and open **Vault** to find it later.

Check the offer terms with the issuing merchant before redeeming. A saved coupon may have expired or have restrictions.

## Support and privacy

Visit the [project website](https://chetank2.github.io/coupontracker/) or read the [privacy policy](https://chetank2.github.io/coupontracker/privacy.html).

Report bugs in [GitHub Issues](https://github.com/chetank2/coupontracker/issues). Keep personal details and redeem codes out of public reports. For support, privacy questions or grievances, email the developer and grievance officer, Chetan K (chetank2), at [mymailchetan25@gmail.com](mailto:mymailchetan25@gmail.com).

## Working with this branch

Build the older Android app with `./gradlew :app:assembleDebug`. See the [testing instructions](TESTING_INSTRUCTIONS.md) for this branch. Earlier build reports and implementation notes are in the [documentation archive](https://github.com/chetank2/coupontracker/tree/0d88a9908b4696f2cf0a5f6c1c00ba1530feea8c/docs/archive).

## License

This project is licensed under the MIT License - see the [LICENSE](https://github.com/chetank2/coupontracker/blob/0d88a9908b4696f2cf0a5f6c1c00ba1530feea8c/LICENSE) file for details.
