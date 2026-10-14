package com.qurangarden.app.quran

import com.qurangarden.core.audio.AudioReader
import com.qurangarden.core.audio.PassiveListeningEligibility
import com.qurangarden.core.audio.PassiveListeningLease

/** A transport tap cannot resume an old reader after its owner or visible scope changed. */
internal fun PassiveListeningEligibility.mayControl(lease: PassiveListeningLease): Boolean =
    foreground && childExists && selectedChildId == lease.childId && reader == lease.reader &&
        !learningActive && !parentOpen && !gateOpen

/** Legacy absence selects the original reader; corrupt/unknown references never silently do. */
internal fun storedPassiveReaderMatches(reference: String?, reader: AudioReader): Boolean =
    if (reference == null) reader == AudioReader.DEFAULT else AudioReader.fromRef(reference) == reader
