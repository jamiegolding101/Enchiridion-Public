# ChatGPT integration — decisions and next steps

## Practitioner trial 0.85

The [paired Fern inbox](PRACTITIONER-085.md) uses the local Node client with the practitioner’s own account. It can send only the approved fictional sources after a separate permission and preview. The Squarespace walkthrough uses fixed examples. Neither the Android journal’s saved accounts nor its archive are connected to the practitioner session.

## Android 0.36 owner pilot

Connecting from AI summaries returns to the account controls. Choose the fictional example to test with fixed data. Check the exact preview, cancel, then reopen and load models. Only Send starts inference. An interrupted stream or failed response must leave the archive unchanged. See [the two-phone checks](QA-ANDROID-036.md).

Keep the pilot owner-only. The [local client flow](https://developers.openai.com/siwc/token-sharing-open-source) and [registered client review requirements](https://developers.openai.com/siwc/request-client-id) do not establish approval for this private beta. No external access has been confirmed.

### Investigating sign-in and usage

The Android pilot opens an external browser. It waits for the loopback callback, checks the state and issued client, then completes exchange and identity validation when Enchiridion is in the foreground and unlocked. The Return link targets the initiating package. It only brings the app forward. An unchanged browser login page does not establish whether the callback reached the phone. Look for **Finishing sign-in**, then the connected account in **AI summaries**. The browser can have a different session from the app.

A saved connection and a successful model list confirm separate steps from generation. Check the account shown in the preview. On that account, inspect [ChatGPT Settings → Usage](https://chatgpt.com/settings/usage) under **App limits → Enchiridion → Manage limits**, if listed. Compare the weekly cap with consumption and any displayed reset time. [OpenAI’s usage guide](https://help.openai.com/en/articles/20001542-using-your-chatgpt-plan-in-other-apps-and-sites) also describes workspace controls. Leave billing and credit settings unchanged.

An explicit `subscription_sharing_usage_limit_exceeded` stops generation even if it arrives inside a stream. Do not infer a specific reset time or quota pool from that code. A generic HTTP 429 alone cannot establish plan exhaustion. A temporary usage lookup failure is separate. See [provider recovery guidance](https://developers.openai.com/siwc/token-sharing-open-source/errors-and-recovery). For a persistent mismatch, give OpenAI Support the approximate time, time zone and request ID if shown. Keep credentials, callback URLs, prompts and replies private.

## Earlier results

Updated 15 December 2026. See the [earlier device and simulator results](QA-2026-12-13.md), [iPhone and Android checks](QA-2026-12-14.md) and [Android access tests](QA-2026-12-15.md).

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

### Android 0.19 release decision · 18 December 2026

The owner confirmed this is a private Equinox and Solstice product beta. **Hold invitations for the direct ChatGPT pilot pending confirmation from OpenAI.** The [quickstart](https://developers.openai.com/siwc/quickstart) limits private access to selected clients. The [OpenAI Cookbook](https://developers.openai.com/cookbook/articles/sign-in-with-chatgpt) distinguishes personal projects running locally from selected private apps. Its example of sharing with friends uses an open-source desktop app. Free invitations and local storage alone do not establish eligibility.

Android 0.19 uses the [local registration protocol](https://developers.openai.com/siwc/token-sharing-open-source/sign-in). ChatGptPlanProtocol requests dynamic registration and direct plan permissions. ChatGptPlanClient listens on 127.0.0.1. The custom Android return link brings the app forward after the browser callback. It does not receive the OAuth code.

1. Seek written confirmation of private app access, plan use and the permitted callback using the [draft below](#distribution-question-for-openai). The [interest form](https://openai.com/form/sign-in-with-chatgpt-interest/) requests access. [Support](https://help.openai.com/en/articles/6614161-how-can-i-contact-support) can be asked for clarification. Neither submission grants approval. Contact requires owner permission.
2. If OpenAI confirms dynamic registration for this beta, retain it. After permission to distribute, verify one external tester's own eligible Plus or Pro account on an independent installation. Check the account and models, preview synthetic text, send once and reopen the saved reply. Sign-in alone is insufficient.
3. If a registered client is required, obtain access to OAuth apps and explicit plan permissions. Confirm the approved model and inference contract before coding. For the [direct Android route](https://developers.openai.com/siwc/native-mobile), register an exact HTTPS callback on a controlled domain. Configure Android App Links and [assetlinks.json](https://developer.android.com/training/app-links/configure-assetlinks) for au.equinoxsolstice.enchiridion.privatebeta and its installed signing certificate. Use Chrome Custom Tabs, PKCE, state and nonce. Keep the client secret-free and require fresh consent for the new registration. Preserve the journal, drafts and saved replies.
4. For that registered client, [test within the registering Platform organisation, complete review and publish the OAuth client](https://developers.openai.com/siwc/request-client-id) with owner approval before outside sign-in. Sharing a ChatGPT workspace is insufficient. OAuth publication does not require making the journal repository public.
5. If access is delayed, propose a separate offline pilot build with direct connection disabled. This requires owner agreement before distribution and leaves the direct AI milestone open. No paid fallback.

Following the [usage guidelines](https://developers.openai.com/siwc/ui-ux-guidelines), the Android 0.18 kit and iPhone source offer **Manage usage** by the model picker. It opens [ChatGPT usage settings](https://chatgpt.com/settings/usage). Check the account in the browser before changing limits. The link sends no journal text or account identifier.

Following [OpenAI’s recovery guidance](https://developers.openai.com/siwc/token-sharing-open-source/errors-and-recovery), Android 0.18 treats HTTP 403 on models or responses as a restriction. The preview stops offering retries. It preserves the connection and earlier summaries. A refusal alone does not establish whether the cause is the account, workspace, region or app permissions.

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

> **Can invited Android and iPhone testers use their own ChatGPT plans in Enchiridion?**
>
> Hello OpenAI Support,
>
> Equinox and Solstice Health and Wellness is developing Enchiridion, a private, closed-source wellbeing journal. We’re planning a free, invitation-only beta via a private Android APK and Apple TestFlight. Testers will be outside our OpenAI Platform organisation.
>
> The journal works offline. For an optional AI review, the user can inspect the exact text and must choose Send before the phone shares it directly with OpenAI.
>
> Could you confirm separately for Android and iPhone whether these testers can sign in with ChatGPT and use their own ChatGPT plans for these requests? We want to avoid separate API billing.
>
> Both apps use OAuth with PKCE, `dynamic_agent_client`, a loopback callback at `http://127.0.0.1:<port>/auth/callback` on a temporary port, and the `resource.invoke` and `chatgpt.tokens.use.direct` scopes. Is this setup permitted for this beta? If a different setup is required, how do we register a private native client, obtain any required review and configure the callback and model access?
>
> Thank you.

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
