    // Insert into GymBackupTest from tag v0.1 and run this test with V01_FIXTURES set.
    @Test fun generateShippedFixtures() = runBlocking {
        val output = File(requireNotNull(System.getenv("V01_FIXTURES")))
        start()
        gym.reportPain(requireNotNull(active().position), BodyArea.WRIST, "fixture")
        while (true) {
            val session = active()
            val at = session.position ?: break
            val result = when {
                session.awaitingPainDecision -> gym.skipSlot(at)
                at.isWarmup -> gym.logWarmup(at, 5_000, 8)
                at.clusterPart == null -> gym.logSet(at, 20_000, 8, SetRating.OK)
                at.clusterPart == session.currentSlot!!.clusterPattern!!.lastIndex ->
                    gym.finishCluster(at, 20_000, 2, SetRating.OK)
                else -> gym.logClusterPart(at, 20_000, 2)
            }
            assertEquals(LogResult.Saved(at), result)
            gym.timer.skip()
        }
        assertEquals(SessionStatus.COMPLETED, gym.finish()!!.status)
        gym.setMovementLimits(setOf(BioTag.OVERHEAD), false, null)
        assertTrue(gym.start(SessionVariant.SHORT, emptyMap()) is StartResult.Started)
        val at = requireNotNull(active().position)
        assertEquals(LogResult.Saved(at), gym.logWarmup(at, 7_500, 8))
        gym.timer.adjust(15)
        backup = gym.backup(context, 1)
        assertEquals(3, export().schemaVersion)
        File(output, "shipped-v01.bsbak").writeBytes(bytes)
        db.close()
        context.getDatabasePath(name).copyTo(File(output, "shipped-v01.db"), overwrite = true)
        Unit
    }
