package gb.paintdev.funcommands

import gb.paintdev.LogToWebhookOrSomethingIdfk
import gb.paintdev.UserIdConfiguration
import gb.paintdev.funcommands.api.ExploreCommands
import gb.paintdev.funcommands.api.MediaCommands
import gb.paintdev.funcommands.api.PokemonCommands
import gb.paintdev.funcommands.api.SpaceCommands
import gb.paintdev.funcommands.api.WikiCommands
import gb.paintdev.funcommands.api.WorldAndGeekCommands
import gb.paintdev.funcommands.games.AvatarFxCommands
import gb.paintdev.funcommands.games.BoardAndCardGames
import gb.paintdev.funcommands.games.PartyAndDuelGames
import gb.paintdev.funcommands.games.StrategyAndArcadeGames
import gb.paintdev.funcommands.games.TriviaAndQuizGames
import gb.paintdev.funcommands.games.WordleAndHangmanGames
import net.dv8tion.jda.api.events.interaction.ModalInteractionEvent
import net.dv8tion.jda.api.events.interaction.command.CommandAutoCompleteInteractionEvent
import net.dv8tion.jda.api.events.interaction.command.SlashCommandInteractionEvent
import net.dv8tion.jda.api.events.interaction.component.ButtonInteractionEvent
import net.dv8tion.jda.api.events.interaction.component.StringSelectInteractionEvent
import net.dv8tion.jda.api.hooks.ListenerAdapter
import net.dv8tion.jda.api.interactions.callbacks.IReplyCallback

internal class FunCommandListener(
    private val userIdConfiguration: UserIdConfiguration
) : ListenerAdapter() {

    private inline fun runLogged(context: String, callback: IReplyCallback? = null, action: () -> Unit) {
        try {
            action()
        } catch (throwable: Throwable) {
            LogToWebhookOrSomethingIdfk.logException(context, throwable)
            if (throwable is Error) {
                throw throwable
            }
            if (callback != null && !callback.isAcknowledged) {
                try {
                    callback.reply("Something went wrong while running that command. Try again in a moment!")
                        .setEphemeral(true)
                        .queue({}, {})
                } catch (_: Exception) {
                }
            }
        }
    }

    override fun onSlashCommandInteraction(event: SlashCommandInteractionEvent) {
        if (event.name !in FunCommandRegistry.commandNames) return
        // MyBotListener runs first and replies with the ban message for slash commands;
        // returning silently here avoids double-acknowledging the interaction.
        if (userIdConfiguration.isBanned(event.user.idLong)) return

        runLogged("Uncaught exception while handling fun command /${event.name}", event) {
            when (event.name) {
                "wiki" -> WikiCommands.handleWikiSlash(event)
                "wikirace" -> WikiCommands.handleWikiRaceSlash(event)
                "pokemon" -> PokemonCommands.handleSlash(event)
                "space" -> SpaceCommands.handleSlash(event)
                "steam" -> MediaCommands.handleSteamSlash(event)
                "anime" -> MediaCommands.handleAnimeSlash(event)
                "music" -> MediaCommands.handleMusicSlash(event)
                "show" -> MediaCommands.handleShowSlash(event)
                "weather" -> ExploreCommands.handleWeatherSlash(event)
                "urban" -> ExploreCommands.handleUrbanSlash(event)
                "xkcd" -> ExploreCommands.handleXkcdSlash(event)
                "word" -> ExploreCommands.handleWordSlash(event)
                "recipe" -> ExploreCommands.handleRecipeSlash(event)
                "color" -> ExploreCommands.handleColorSlash(event)
                "critter" -> ExploreCommands.handleCritterSlash(event)
                "hn" -> ExploreCommands.handleHnSlash(event)
                "trivia" -> TriviaAndQuizGames.handleTriviaSlash(event)
                "higherlower" -> TriviaAndQuizGames.handleHigherLowerSlash(event)
                "flagguess" -> TriviaAndQuizGames.handleFlagGuessSlash(event)
                "wordle" -> WordleAndHangmanGames.handleWordleSlash(event)
                "hangman" -> WordleAndHangmanGames.handleHangmanSlash(event)
                "connect4" -> BoardAndCardGames.handleConnect4Slash(event)
                "2048" -> BoardAndCardGames.handle2048Slash(event)
                "blackjack" -> BoardAndCardGames.handleBlackjackSlash(event)
                "mines" -> BoardAndCardGames.handleMinesSlash(event)
                "wavelength" -> PartyAndDuelGames.handleWavelengthSlash(event)
                "duel" -> PartyAndDuelGames.handleDuelSlash(event)
                "quickdraw" -> PartyAndDuelGames.handleQuickdrawSlash(event)
                "bracket" -> PartyAndDuelGames.handleBracketSlash(event)
                "avatarfx" -> AvatarFxCommands.handleSlash(event)
                "minecraft" -> WorldAndGeekCommands.handleMinecraftSlash(event)
                "geo" -> WorldAndGeekCommands.handleGeoSlash(event)
                "github" -> WorldAndGeekCommands.handleGithubSlash(event)
                "mtg" -> WorldAndGeekCommands.handleMtgSlash(event)
                "riddle" -> WorldAndGeekCommands.handleRiddleSlash(event)
                "chess" -> StrategyAndArcadeGames.handleChessSlash(event)
                "battleship" -> StrategyAndArcadeGames.handleBattleshipSlash(event)
                "tictactoe" -> StrategyAndArcadeGames.handleTicTacToeSlash(event)
                "memory" -> StrategyAndArcadeGames.handleMemorySlash(event)
                "anagram" -> StrategyAndArcadeGames.handleAnagramSlash(event)
            }
        }
    }

    override fun onButtonInteraction(event: ButtonInteractionEvent) {
        val id = event.componentId
        if (!id.startsWith(PREFIX)) return
        if (userIdConfiguration.isBanned(event.user.idLong)) {
            event.reply(BANNED_MESSAGE).setEphemeral(true).queue()
            return
        }
        val parts = id.split(':')
        if (parts.size < 3) return

        runLogged("Uncaught exception while handling fun button $id", event) {
            when (parts[1]) {
                "wiki", "otd", "wikirace" -> WikiCommands.handleButton(event, parts)
                "poke", "wtp", "pokebattle" -> PokemonCommands.handleButton(event, parts)
                "space" -> SpaceCommands.handleButton(event, parts)
                "media" -> MediaCommands.handleButton(event, parts)
                "explore" -> ExploreCommands.handleButton(event, parts)
                "trivia", "hl", "flag" -> TriviaAndQuizGames.handleButton(event, parts)
                "wordle", "hangman" -> WordleAndHangmanGames.handleButton(event, parts)
                "c4", "2048", "bj", "mines" -> BoardAndCardGames.handleButton(event, parts)
                "wave", "duel", "qd", "bracket" -> PartyAndDuelGames.handleButton(event, parts)
                "world" -> WorldAndGeekCommands.handleButton(event, parts)
                "chess", "bship", "ttt", "mem", "anagram" -> StrategyAndArcadeGames.handleButton(event, parts)
            }
        }
    }

    override fun onStringSelectInteraction(event: StringSelectInteractionEvent) {
        val id = event.componentId
        if (!id.startsWith(PREFIX)) return
        if (userIdConfiguration.isBanned(event.user.idLong)) {
            event.reply(BANNED_MESSAGE).setEphemeral(true).queue()
            return
        }
        val parts = id.split(':')
        if (parts.size < 3) return

        runLogged("Uncaught exception while handling fun select menu $id", event) {
            when (parts[1]) {
                "wikirace" -> WikiCommands.handleSelect(event, parts)
                "wave" -> PartyAndDuelGames.handleSelect(event, parts)
            }
        }
    }

    override fun onModalInteraction(event: ModalInteractionEvent) {
        val id = event.modalId
        if (!id.startsWith(PREFIX)) return
        if (userIdConfiguration.isBanned(event.user.idLong)) {
            if (!event.isAcknowledged) {
                event.reply(BANNED_MESSAGE).setEphemeral(true).queue({}, {})
            }
            return
        }
        val parts = id.split(':')
        if (parts.size < 3) return

        runLogged("Uncaught exception while handling fun modal $id", event) {
            when (parts[1]) {
                "wikirace" -> WikiCommands.handleModal(event, parts)
                "wordle", "hangman" -> WordleAndHangmanGames.handleModal(event, parts)
                "wave" -> PartyAndDuelGames.handleModal(event, parts)
                "chess", "bship", "anagram" -> StrategyAndArcadeGames.handleModal(event, parts)
            }
        }
    }

    override fun onCommandAutoCompleteInteraction(event: CommandAutoCompleteInteractionEvent) {
        if (event.name !in FunCommandRegistry.commandNames) return
        if (userIdConfiguration.isBanned(event.user.idLong)) {
            event.replyChoices(emptyList()).queue()
            return
        }

        runLogged("Uncaught exception while handling fun autocomplete /${event.name}") {
            when (event.name) {
                "wiki", "wikirace" -> WikiCommands.handleWikiAutocomplete(event)
            }
        }
    }

    private companion object {
        const val PREFIX = "fun:"
        const val BANNED_MESSAGE = "Your account has been restricted from using very good bot."
    }
}
