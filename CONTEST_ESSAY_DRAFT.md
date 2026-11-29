# Contest essay — working draft

The [official rules](https://kotlinconf.com/contest-rules/) require a 300-word essay covering the entrant's background, project idea and technologies. This draft is incomplete: add a truthful personal introduction and edit the combined essay to 300 words before submission.

## Personal introduction to supply

Add approximately 60–80 words about your current/recent educational program, relevant professional or project experience, previous programming technologies, and why this problem matters to you. Those facts have not been supplied, so they are not invented here.

## Project and technology draft

Huddle starts with a familiar situation: people are together, but their devices do not share an easy place to create. It turns nearby Android phones, iPhones and Macs into an accountless creative space without requiring internet access or a common Wi-Fi network.

Participants choose a name and living Orbital identity, discover each other, and explicitly accept an invitation. They can draw simultaneously on an expansive canvas, add notes and photos, move and transform objects, and keep independent views. Draw & Guess gives the shared space a social purpose, with private artist clues, timed turns and scoring. Local drafts, saved huddles, replay and PNG export let the result outlast the session.

Kotlin Multiplatform shares the canvas models, host-authoritative editing rules, game logic, repositories, synchronization protocol, local storage and Compose interface. Thin platform adapters provide nearby transport, image processing and file access. Bounded messages, conditional per-person undo and explicit admission protect the shared state without putting transport or storage logic inside composables.

The project emphasizes a complete offline interaction across devices rather than a collection of disconnected demonstrations. Its repository includes reproducible launch instructions, automated checks, an auditable source-sharing report and an explicit platform capability matrix. Hardware results and unsupported browser or desktop nearby capabilities are documented separately from code that compiles.

## Before submitting

- Add the personal introduction using confirmed facts.
- Keep only capabilities demonstrated by the final build and actual acceptance evidence.
- Edit the combined essay to 300 words and recheck the official form.
- Submit manually with the final public GitHub link; this file is not a submission.
