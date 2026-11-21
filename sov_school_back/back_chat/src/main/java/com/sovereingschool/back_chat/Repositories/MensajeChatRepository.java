package com.sovereingschool.back_chat.Repositories;

import org.springframework.data.mongodb.repository.MongoRepository;

import com.sovereingschool.back_chat.Models.MensajeChat;

public interface MensajeChatRepository extends MongoRepository<MensajeChat, String> {

}
