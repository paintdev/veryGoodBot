# very good bot
A Discord bot made in Kotlin and partially Java
<br>
[Invite Bot](https://discord.com/oauth2/authorize?client_id=1558861976493621298)
## Self-hosting
> 1. Java 26+ is required. [Get JDK/JRE 26](https://adoptium.net/en-GB/temurin/releases?version=26&os=any&arch=any&mode=filter)
> <br>
> 2. [Get the latest binary from Releases](https://github.com/paintdev/veryGoodBot/releases/latest/)
> <br>
> 3. In the same directory as your binary, make a .env file and a userIDs.txt file.
> <br>
> 4. In your .env file paste this and replace YOURTOKENHERE and YOURCLIENTIDHERE with the proper details from [Discord](https://discord.com/developers/applications).
```env
DISCORD_TOKEN=YOURTOKENHERE
CLIENT_ID=YOURCLIENTIDHERE
```
> 5. In your userIDs.txt file, you require at least one owner rank. Here is an example of a very simple userIDs.txt file.
```txt
youruserid --owner --allAccess --host
anotheruserid --co-owner --allAccess
badpersonuserid --banned
```
> 6. Then just launch the binary with Java `java -jar WhateverTheFileNameIs.jar`