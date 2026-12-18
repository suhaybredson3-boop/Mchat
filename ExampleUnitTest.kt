package com.example

import com.example.data.model.ChatConversation
import com.example.data.model.DeliveryState
import com.example.data.model.MessageType
import com.example.data.repository.ChatRepository
import com.example.data.repository.UserRepository
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ExampleUnitTest {

  @Test
  fun stableChatId_isDeterministicAndSymmetric() {
    val chatA = ChatRepository.stableChatId("uid_alpha", "uid_zeta")
    val chatB = ChatRepository.stableChatId("uid_zeta", "uid_alpha")
    assertEquals("uid_alpha_uid_zeta", chatA)
    assertEquals(chatA, chatB)
  }

  @Test
  fun conversationHelpers_resolvePeerMetadataAndTyping() {
    val conv = ChatConversation(
      id = "u1_u2",
      participantIds = listOf("u1", "u2"),
      participantNames = mapOf("u1" to "Amina", "u2" to "Hassan"),
      participantPhotos = mapOf("u1" to "", "u2" to "https://example.com/h.jpg"),
      unreadCounts = mapOf("u1" to 3L, "u2" to 0L),
      typing = mapOf("u1" to false, "u2" to true)
    )

    assertEquals("u2", conv.peerId("u1"))
    assertEquals("Hassan", conv.peerDisplayName("u1"))
    assertEquals("https://example.com/h.jpg", conv.peerPhotoUrl("u1"))
    assertNull(conv.peerPhotoUrl("u2"))
    assertEquals(3, conv.unreadCountFor("u1"))
    assertTrue(conv.isPeerTyping("u1"))
    assertFalse(conv.isPeerTyping("u2"))
  }

  @Test
  fun enums_parseSafelyWithDefaults() {
    assertEquals(MessageType.VOICE, MessageType.fromRaw("VOICE"))
    assertEquals(MessageType.TEXT, MessageType.fromRaw("UNKNOWN"))
    assertEquals(DeliveryState.READ, DeliveryState.fromRaw("READ"))
    assertEquals(DeliveryState.SENT, DeliveryState.fromRaw(null))
  }

  @Test
  fun regexValidation_acceptsValidHandlesAndMataanIds() {
    assertTrue(UserRepository.USERNAME_REGEX.matches("amina_mataan"))
    assertFalse(UserRepository.USERNAME_REGEX.matches("Ab"))
    assertTrue(UserRepository.MATAAN_ID_REGEX.matches("MT-1A2B3C4D"))
    assertFalse(UserRepository.MATAAN_ID_REGEX.matches("1A2B3C4D"))
  }

  @Test
  fun phoneNumber_normalizationAndLookupDetection() {
    assertEquals("252615551234", UserRepository.normalizePhoneDigits("+252 61 555-1234"))
    assertEquals("252615551234", UserRepository.normalizePhoneDigits("00252 615 551 234"))
    assertEquals("+252615551234", UserRepository.formatStoredPhoneNumber("+252 61 555 1234"))
    assertEquals("+252615551234", UserRepository.formatStoredPhoneNumber("00252615551234"))
    assertEquals("0615551234", UserRepository.formatStoredPhoneNumber("061 555 1234"))
    assertTrue(UserRepository.isLikelyPhoneInput("+252 61 555 1234"))
    assertTrue(UserRepository.isLikelyPhoneInput("0615551234"))
    assertFalse(UserRepository.isLikelyPhoneInput("@amina_mataan"))
    assertFalse(UserRepository.isLikelyPhoneInput("12345"))
  }
}
