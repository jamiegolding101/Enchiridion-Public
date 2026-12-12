# ChatGPT integration — decisions and next steps

Updated 13 December 2026. See the [device and simulator results](QA-2026-12-13.md) for the boundary between live testing and synthetic coverage.

## Android and iOS 0.13 pilot

Open **Menu → AI summaries** and enable summaries. For direct access, choose **Connect ChatGPT** on Android or **Continue with ChatGPT** on iPhone. Complete browser sign-in. Choose the categories and date range and select **Generate insights**. This creates the preview on the device. Read the full preview and check the selected account. **Load ChatGPT models** sends no entries. Choose a model and tap **Send to ChatGPT** to share the preview. A completed reply is saved with the generation date, source dates and model. Reopen it under **Saved summaries**. Manual copying and saving remain available.

The default is 30 days of enabled habit totals and counts. Daily writing is off by default. Full history requires separate confirmation and includes daily entries through today. The pilot excludes structured meal descriptions and social contact names from habit logs. Journal text in the daily writing category may contain names and other private details. Selections over the prompt size limit must be narrowed.

The Android clipboard labels manual prompts sensitive. The ChatGPT link contains no journal text. Withdrawing consent deletes local replies, stops outstanding requests, disconnects accounts and attempts remote revocation. Local registration IDs remain available for later sign-in. Manage already shared material separately in ChatGPT. If remote sign-out is uncertain, use ChatGPT Settings to disconnect Enchiridion.

iOS limits clipboard sharing to the current device and sets a five-minute expiration. Clipboard cleanup on withdrawal applies to the prompt copied during the current app session. Each platform uses the trackers it already supports. The iOS prompt currently combines food logs into one count. The 0.13 iOS source adds Sleep/Energy values and includes intentions, daily goals and guided answers only when daily writing is selected.

## Owner decisions

- Start with insights across habits and journal entries.
- The first pilot is for the owner alone.
- Full journal history may be considered only after explicit opt-in.
- Generate insights only when the user taps **Generate insights**.
- Withdrawing AI consent deletes all saved AI insights and leaves the original journal entries intact.
- Prioritize affordability: ideally users connect a ChatGPT account, with useful access for free accounts and greater capacity for paid subscribers.
- Keep the existing repository private and preserve its root license. Public release needs a separate decision.
- Journaling and charts must be free, with AI available within the user's supported free limits. No guaranteed or unlimited free AI allowance is required.

## Current documented account routes

OpenAI now documents Sign in with ChatGPT and an optional, separate permission to use a ChatGPT plan. Identity sign-in does not grant journal access or access to ChatGPT conversations or memories. Plan usage consumes the user's existing allowance; it does not create a new allowance.

Both native prototypes use the documented local-app registration flow. Enchiridion has no reviewed public OAuth client. A successful owner check does not settle eligibility for wider distribution. Confirm the supported route before inviting testers.

The local flow opens a system browser and accepts the provider callback only at the loopback listener. The issued client, state, nonce, PKCE challenge, issuer, intended audience, signature and plan scopes are checked. A reviewed native client uses registered HTTPS links. Never embed an API key or OAuth secret. Direct prompts use `store: false` and `stream: true` with self-contained user input.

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

1. Can the local-app flow be distributed to invited testers on both platforms, or will a reviewed mobile client be required?
2. Should the first insight compare sleep, mood and energy, goal completion, or a user-selected question? Which categories should be excluded by default?
3. Where will users read and revisit insights, and should they be able to correct an interpretation or hide it?
4. Can a real iPhone complete the sign-in, model selection, consent and revocation flow?
