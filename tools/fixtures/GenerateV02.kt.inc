    // Insert into GymBackupTest from tag v0.2 and run this test with V02_FIXTURES set.
    @Test fun generateShippedFixtures() = runBlocking {
        val output = File(requireNotNull(System.getenv("V02_FIXTURES")))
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
        val app = gym.container(backup)
        app.goals.save(GoalDraft(GoalDirection.GAIN, arm = Span(320, 340)), false)
        app.goals.addMeasurement(MeasureKind.ARM, 331, clock.instant())
        app.focus.setFocus(setOf(Muscle.BACK))
        photo()
        backup = gym.backup(context, 2)
        assertEquals(5, export(true).schemaVersion)
        File(output, "shipped-v02.bsbak").writeBytes(bytes)
        db.close()
        context.getDatabasePath(name).copyTo(File(output, "shipped-v02.db"), overwrite = true)
        Unit
    }
