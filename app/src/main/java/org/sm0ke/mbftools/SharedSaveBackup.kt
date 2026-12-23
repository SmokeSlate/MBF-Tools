package org.sm0ke.mbftools

internal enum class SaveSource { GAME, DATAKEEPER }
internal class SaveConflict(val names: List<String>) :
    IllegalStateException("The game and DataKeeper have different saves. Both copies were backed up.")

// DataKeeper restores these from its own process on the next game launch.
// Creating files under Android/data as shell can prevent the game from writing them.
internal class SharedSaveBackup(
    private val game: String,
    private val keeper: String,
    private val backup: String,
    private val onSnapshot: (String) -> Unit = {}
) {
    private val names = "PlayerData.dat PlayerData.dat.bak AvatarData.dat ControllerProfiles.dat ControllerProfiles.dat.bak"

    fun snapshot(run: (String) -> String): List<String> = run("""
            set -e
            if ! ls -a $game >/dev/null 2>&1; then
              echo "Cannot read the game saves. Open Beat Saber once, close it and retry setup." >&2
              exit 1
            fi
            mkdir -p $backup/datakeeper
            for f in $names; do
              if [ -f $game/${'$'}f ]; then
                cp $game/${'$'}f $backup/${'$'}f
                cmp $game/${'$'}f $backup/${'$'}f
              fi
              if [ -f $keeper/${'$'}f ]; then
                cp $keeper/${'$'}f $backup/datakeeper/${'$'}f
                cmp $keeper/${'$'}f $backup/datakeeper/${'$'}f
                if [ -f $backup/${'$'}f ] && ! cmp -s $backup/${'$'}f $backup/datakeeper/${'$'}f; then echo ${'$'}f; fi
              fi
            done
        """.trimIndent()).lines().filter { it.isNotBlank() }.also { onSnapshot(backup) }

    fun stage(choice: SaveSource?, run: (String) -> String) {
        val conflicts = snapshot(run)
        if (conflicts.isNotEmpty() && choice == null) throw SaveConflict(conflicts)

        val preferKeeper = if (choice == SaveSource.DATAKEEPER) "true" else "false"
        run("""
            set -e
            mkdir -p $keeper
            for f in $names; do
              src=$backup/${'$'}f
              if [ -f $backup/datakeeper/${'$'}f ] && { $preferKeeper || [ ! -f ${'$'}src ]; }; then
                src=$backup/datakeeper/${'$'}f
              fi
              if [ -f ${'$'}src ]; then
                cp ${'$'}src $keeper/${'$'}f.mbf-tmp
                cmp ${'$'}src $keeper/${'$'}f.mbf-tmp
                mv $keeper/${'$'}f.mbf-tmp $keeper/${'$'}f
                cmp ${'$'}src $keeper/${'$'}f
              fi
            done
        """.trimIndent())
    }
}
