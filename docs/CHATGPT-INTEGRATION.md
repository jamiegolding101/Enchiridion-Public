# ChatGPT integration — decisions and next steps

Updated 13 December 2026. See the [device and simulator results](QA-2026-12-13.md) for the boundary between live testing and synthetic coverage.

## Android and iOS 0.15 pilot

Open **Menu → AI summaries** and enable summaries. Choose **Connect ChatGPT** on Android or **Continue with ChatGPT** on iPhone. Complete browser sign-in. With a connected account, **Insights** opens the full preview and loads the model list. Loading the list shares no entries. Check the account, model, date range, day and review counts and **Preview exact text** before choosing **Send entire journal**. **View latest summary** reopens the most recent saved reply.

The shortcut covers supported habits, daily writing, goals, completion updates and weekly, monthly, quarterly and yearly reviews through today. Structured meal descriptions and social contact names are excluded. Free text can still contain private details. For a smaller selection, open **Menu → AI summaries**. Custom generation starts with 30 days of habits. Select categories, tap **Generate insights**, review the prompt and choose a model before **Send to ChatGPT**. Full history with writing includes period reviews.

Selections longer than 48,000 UTF-16 units are split into parts. The preview shows each part and the total request count before a single explicit send. ChatGPT summarises each part and combines up to ten results per request until one final reply remains. These intermediate results depend on the model and may omit details. All requests consume plan usage. A failed or cancelled part stops the sequence. The archive receives only a completed result and its model, coverage and dates. Manual prompt copying is available for a single custom request.

The Android clipboard labels manual prompts sensitive. The ChatGPT link contains no journal text. Withdrawing consent deletes local replies, stops outstanding requests, disconnects accounts and attempts remote revocation. Local registration IDs remain available for later sign-in. Manage already shared material separately in ChatGPT. If remote sign-out is uncertain, use ChatGPT Settings to disconnect Enchiridion.

iOS limits clipboard sharing to the current device and sets a five-minute expiration. Clipboard cleanup on withdrawal applies to the prompt copied during the current app session. Each platform uses the trackers it already supports. The iOS prompt currently combines food logs into one count. The 0.13 iOS source adds Sleep/Energy values and includes intentions, daily goals and guided answers only when daily writing is selected.

## Owner decisions

- Start with insights across habits and journal entries.
- The first pilot is for the owner alone.
- Full journal history may be considered only after explicit opt-in.
- Generate insights only on explicit send. Opening the shortcut prepares a local preview and loads available models.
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

## Distribution question for OpenAI

**Unsent draft for the owner.** The [interest form](https://openai.com/form/sign-in-with-chatgpt-interest/) asks for a work email, first and last name, company, website, capability and product description. The needed capability is sign-in with permission for AI requests on the user's ChatGPT plan. Confirm the organisation and web address before submitting anything. No app keys, personal journal text or tester identities are needed in this description.

> Enchiridion is a native Android and iPhone journal for a small, free, invitation-only pilot. Daily writing and habit records stay on the phone. When a user explicitly chooses to send a review, the app submits the previewed journal records to OpenAI using that user's ChatGPT plan. Users can reopen a saved reflection and separately share an edited copy. We currently use local dynamic registration, browser sign-in and a loopback callback. Is this supported for private Android and TestFlight distribution, or do we need a reviewed public native client with verified HTTPS callbacks? We need to support testers outside our organisation.

The [public client process](https://developers.openai.com/siwc/request-client-id) restricts pre-publication tests to accounts in the registering OpenAI Platform organisation. This is separate from the local registration used by the owner. No reviewer approval, public client or external tester eligibility has been confirmed.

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
