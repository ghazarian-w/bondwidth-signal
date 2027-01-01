package com.phonepvr.friends.data.reachout

import com.phonepvr.friends.domain.model.InteractionType
import org.junit.Assert.assertEquals
import org.junit.Test

class ReachOutMethodTest {

    @Test
    fun signalReachOutsLogAsSignalInteractions() {
        assertEquals(InteractionType.SIGNAL, ReachOutMethod.SIGNAL.interactionType)
    }

    @Test
    fun otherMethodsKeepTheirTypes() {
        assertEquals(InteractionType.CALL, ReachOutMethod.CALL.interactionType)
        assertEquals(InteractionType.MESSAGE, ReachOutMethod.SMS.interactionType)
        assertEquals(InteractionType.MESSAGE, ReachOutMethod.WHATSAPP.interactionType)
    }
}
