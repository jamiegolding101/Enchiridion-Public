# ChatGPT integration — decisions and next steps

Recorded 10 December 2026. Version 0.12 adds the private ChatGPT handoff to the Android app and the iOS source. Direct account connection remains under investigation.

## Android and iOS 0.12 pilot

Open **Menu → AI summaries**, enable the pilot, choose the date range and categories, and tap **Generate insights**. Review the exact prompt, use **Copy prompt**, then **Open ChatGPT**. Paste and send the prompt using your own account. Free use depends on the limits in ChatGPT. Return and choose **Add ChatGPT reply** if you want to keep the response in Enchiridion.

The default is 30 days of enabled habit totals and counts. Daily writing is off by default. Full history requires separate confirmation and includes daily entries through today. The pilot excludes structured meal descriptions and social contact names from habit logs. Journal text in the daily writing category may contain names and other private details. Selections over the prompt size limit must be narrowed.

The app marks the copied prompt sensitive and opens ChatGPT without putting any journal text into the URL. Withdrawing consent clears saved replies and the app’s prompt from the current clipboard if it is still there. The original journal and trackers remain on the device. Use ChatGPT’s own controls to manage any copy sent there. Temporary Chat keeps the conversation out of history and may retain a copy for a limited time. [ChatGPT Free tier](https://help.openai.com/en/articles/9275245-using-chatgpts-free-tier-faq) · [Temporary Chat](https://help.openai.com/en/articles/8914046-temporary-chat-faq)

iOS limits clipboard sharing to the current device and sets a five-minute expiration. Clipboard cleanup on withdrawal applies to the prompt copied during the current app session. Each platform uses the trackers it already supports. The iOS prompt currently combines food logs into one count. The 0.13 iOS source adds Sleep/Energy values and includes intentions, daily goals and guided answers only when daily writing is selected.

## Owner decisions

- Start with insights across habits and journal entries.
- The first pilot is for the owner alone.
- Full journal history may be considered only after explicit opt-in.
- Generate insights only when the user taps **Generate insights**.
- Withdrawing AI consent deletes all saved AI insights and leaves the original journal entries intact.
- Prioritize affordability: ideally users connect a ChatGPT account, with useful access for free accounts and greater capacity for paid subscribers.
- Open-source publication is acceptable; choose a license before publication.
- Journaling and charts must be free, with AI available within the user's supported free limits. No guaranteed or unlimited free AI allowance is required.

## Current documented account routes

OpenAI now documents Sign in with ChatGPT and an optional, separate permission to use a ChatGPT plan. Identity sign-in does not grant journal access or access to ChatGPT conversations or memories. Plan usage consumes the user's existing allowance; it does not create a new allowance.

Commercial Sign in with ChatGPT currently requires participation in a selected partner program. Client registration, review and publication are documented. Enchiridion has no registered client or confirmed program eligibility. The open-source/local-app plan-usage route has separate documentation and eligibility; the future publication and licensing model must be decided before choosing it. Do not promise that a free ChatGPT account will provide unrestricted in-app inference.

Mobile sign-in uses the system browser, PKCE, state/nonce validation and a registered HTTPS App Link. An API key or OAuth client secret must not be bundled in the APK. If plan usage is used, the current preview requires `store: false`, `stream: true`, and explicit context in every request; several normal Responses API parameters and hosted tools are unsupported.

Ordinary API billing remains separate from ChatGPT subscriptions. An API fallback therefore needs a funding decision and an explicit spending cap; it must not silently start charging when a user's ChatGPT allowance is exhausted.

Sources checked on 10 December 2026:

- [Sign in with ChatGPT and supported partners](https://learn.chatgpt.com/docs/sign-in-with-chatgpt)
- [Using a ChatGPT plan in other apps, including free-account availability](https://help.openai.com/en/articles/20001542-using-your-chatgpt-plan-in-other-apps-and-sites)
- [Developer client registration and commercial availability](https://developers.openai.com/siwc/request-client-id)
- [Open-source/local plan usage](https://developers.openai.com/siwc/token-sharing-open-source)
- [Native mobile authentication](https://developers.openai.com/siwc/native-mobile)
- [Plan-usage preview limitations](https://developers.openai.com/siwc/token-sharing-open-source/preview-limitations)
- [Separate ChatGPT and API billing](https://help.openai.com/en/articles/9039756-managing-billing-for-chatgpt-and-the-api-platform)

## Design for direct account integration

Keep journaling and existing charts available offline without an AI subscription. Put AI behind a separate opt-in and a manual action. Show the date range and data categories before each request, offer exclusions, and make it clear that external processing is required. Full-history opt-in is permission to select that history, not permission for continuous background uploads.

Calculate counts and missing-data coverage locally. Ask the model for tentative observations backed by specific entry dates, distinguishing correlation from causation and avoiding diagnosis. Preserve local journal entries as the source of truth. Save AI insights separately, with their source date range, generation date and model. Reuse unchanged summaries to keep repeated full-history analysis affordable.

When the user withdraws AI consent, stop new requests, cancel any request in progress where possible, and discard late results. Delete saved insights and cached AI summaries from app storage, including their dates and source references. Keep the original journal entries and tracker records. Renewed consent starts with an empty insight history.

The consent screen should explain what Enchiridion deletes and describe the provider's retention policy separately. Verify that policy before the pilot sends real journal entries.

## Questions still to resolve

1. Which open-source license should apply? Confirm the local/open-source OAuth route supports this Android pilot before implementing it.
2. Should the first insight compare sleep, mood and energy, goal completion, or a user-selected question? Which categories should be excluded by default?
3. Where will users read and revisit insights, and should they be able to correct an interpretation or hide it?
4. Which GitHub or GitLab repository will hold the source once the owner's first repository is ready?
