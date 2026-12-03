I’m a senior at UCSD doing Maths-Computer Science and Data Science. I’ve been using Kotlin since 2019. Outside coursework I build systems, go to hackathons and occasionally try running ELIZA on a simulated IBM 7094. Modern computers apparently weren't enough of a challenge.

At Falcon Eye I did terrain compression and predictive loading for the offline flight display. At Apple I worked on keyboard infrastructure in Swift and Objective-C, cancelling old inference requests when new input came in. Both meant making software work with the hardware rather than assuming more would be available.

Huddle takes that same approach with people at a table. It connects Androids, iPhones and Macs without accounts, internet or a shared Wi-Fi network. You pick a name, find someone nearby and accept an invitation before sharing anything beyond your public profile.

The shared canvas supports drawing, notes, shapes, photos and annotations. You can pan and zoom independently. Undo only applies to your own accepted changes and protects later edits by other people. Draw & Guess gives the artist a private clue; Connect Four is a slightly more peaceful way of resolving a disagreement. Saved huddles open locally and export as PNGs.

Kotlin Multiplatform deals with the models, editing rules, sync, games and Room persistence. Compose Multiplatform provides the shared interface. Native adapters deal with Bluetooth and platform file I/O. You fix an editing rule once rather than teaching three implementations to agree.

I used the contest starter kit and AI assistance for implementation and review. Real device testing has been less cooperative than unit tests, especially around Bluetooth delivery and recovery. Those limitations are documented.

I want the setup to disappear as quickly as possible so people are spending their time in the act of making something together. Even if that something is a terrible mountain.
