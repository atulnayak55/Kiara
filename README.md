# Kiara

Kiara is an Android AI assistant that operates real mobile apps on behalf of users. It reads the Android accessibility tree, reasons about what is visible on screen, and performs actions such as tapping, typing, opening apps, sending messages, starting navigation, and scheduling tasks.

## How Kiara works

Kiara runs in two modes:

- **Local mode** keeps screen context private on-device.
- **Cloud mode** handles more complex reasoning when a task needs it.

This allows Kiara to stay privacy-aware while still supporting richer, multi-step automation.

## What Kiara can do

Kiara is designed to complete tasks across existing Android apps without hardcoded per-app logic. It can help with workflows such as:

- sending emails
- messaging on WhatsApp or Instagram
- navigating to destinations
- booking transit
- setting reminders

## UI understanding

A compact UI tree parser filters raw accessibility data into a smaller, model-friendly view with labels, roles, resource IDs, and interaction hints. This gives smaller models the context they need to choose the correct actions on screen.

## Personalization and automation

User profiles allow commands like `"message Sarah"` to resolve to a saved contact, Instagram handle, or email address without repeating details.

Kiara also supports:

- event-based rules such as `"if Marco texts me, reply I'm busy"` that trigger from matching notifications
- timed tasks that run through a foreground service at the requested time

## Goal

Kiara's goal is to be a privacy-aware, general-purpose Android agent that works with existing apps as they are, adapts to different interfaces, and completes real tasks with minimal friction.
