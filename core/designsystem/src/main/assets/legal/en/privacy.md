# Privacy Policy

Version 2 · Effective 28 November 2026

This policy explains how Amar Iptv, a media player app made by Amar Elshaer, handles information. Contact: gamerammar343@gmail.com

## Summary

- Your sources, logins, favourites and watch progress stay on your device, and on your own TV or phone when you pair them for the phone remote.
- There are no accounts, no advertising, and we never sell information.
- Anonymous usage statistics help us improve the app. They are on by default and you can turn them off at any time.

## Information stored on your device

The app stores the sources you add (playlist addresses, files, server addresses, usernames and passwords), the catalogue loaded from them, your favourites, Continue Watching and playback positions, and settings such as language and appearance.

Sources and logins are encrypted with a key kept in Android's secure key store. This information is not sent to us. Android backup is turned off for the app, so it is not copied to cloud backups.

## Connections the app makes for you

To load and play content, the app connects directly to the addresses and servers that you add, including to load channel logos and posters. Those providers receive your device's IP address and the details of each request, and their own privacy policies apply.

A source that uses http:// instead of https:// is not encrypted on the network. The app warns you before it uses one.

## Phone remote

You can pair a phone with a TV to use the phone as a remote. This works only directly between your own devices on the same local network; nothing passes through our servers or anyone else's.

- While the app is open on the TV and the phone remote is turned on there, and either the pairing screen is open or a phone is paired, the TV announces its device name and a public identifier of its security certificate on the local network so that phones can find it.
- Pairing needs approval on the TV. The TV keeps each paired phone's name and a one-way hash of its secret; the phone keeps the TV's name, network address, certificate identifier and its secret. These are encrypted with a key kept in Android's secure key store and are not copied to backups.
- The connection between the devices is encrypted, and the phone connects only to the TV it paired with.
- The phone sends remote button presses, text you type into the TV's selected text box, and playlist addresses or server logins that you choose to send; the TV asks before adding them. The TV never sends the contents of its text boxes to the phone.
- While connected, the two devices exchange favourites and watch positions for playlists that both have. Items are identified by codes made from the server's item number or the stream link, not by their titles; for a series episode, its title and season and episode numbers are included. Items in categories locked with the parental PIN are not shared.
- The camera is used only to scan the TV's pairing code when you choose Scan TV code. Images are not stored or sent.
- Removing a phone on the TV, or choosing Forget TV on the phone, ends the pairing.

## Anonymous usage statistics

When usage statistics are on, the app sends a limited set of events to PostHog, a service that processes them for us on servers in the United States:

- the app was opened, moved to the background, installed or updated;
- a source was added or refreshed, with its type (file, address or server login) and a rough size range of its catalogue;
- playback was started, with the type of item (live, film, series or episode);
- a favourite was added or removed, with the type of item;
- the type of error when the app fails, without error details;
- app and device details: app version, Android version, device maker and model, device type, screen size, language, time zone and whether it is an emulator, plus random identifiers for the installation and the session.

These events never include channel or title names, playlist or server addresses, usernames, passwords, or what you watch. Location lookup from your IP address is turned off, and we do not build user profiles.

No statistics are sent before you accept the Terms of Use when you first open the app. You can turn usage statistics off at any time in Settings, under Legal & About.

We keep statistics only as long as they are needed to understand how the app works and to fix problems.

## Sharing

We do not sell, rent or share information for advertising. Usage statistics are shared only with PostHog as our service provider, or when the law requires it.

## Your choices

- Remove a source in the app at any time.
- Remove a paired phone in the TV's Settings, under Phone remote, or choose Forget TV on the phone.
- Clear the app's storage or uninstall the app to delete everything it stored on your device.
- Turn usage statistics off in Settings, under Legal & About.
- Statistics are anonymous, so we usually cannot link them to you. You can still email us with any question or deletion request.

## This website

The website where the app download and these documents are published is hosted by GitHub Pages. GitHub receives visitors' IP addresses and request details under its own privacy statement. The download page asks GitHub for the latest version details directly from your browser. The website uses no cookies, analytics or advertising.

## Children

The app is not directed at children under 13.

## Security

We protect stored sources and phone remote connections with encryption, but no method of storage or transfer is completely secure.

## Changes

When this policy changes, we will update the version and date above. Important changes will also be shown in the app.

## Contact

gamerammar343@gmail.com
