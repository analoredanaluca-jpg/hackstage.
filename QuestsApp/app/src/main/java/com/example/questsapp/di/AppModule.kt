package com.example.questsapp.di

import com.example.questsapp.data.QuestsViewModel
import com.example.questsapp.rewards.data.FakeRewardsRemote
import com.example.questsapp.rewards.data.OfflineFirstRewardsRepository
import com.example.questsapp.rewards.data.RewardsDatabase
import com.example.questsapp.rewards.data.RewardsRemote
import com.example.questsapp.rewards.data.RewardsRepository
import com.example.questsapp.rewards.ui.MyVouchersViewModel
import com.example.questsapp.rewards.ui.RewardsViewModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import org.koin.android.ext.koin.androidContext
import org.koin.core.module.dsl.viewModelOf
import org.koin.dsl.module

val appModule = module {
    single<CoroutineScope> { CoroutineScope(SupervisorJob() + Dispatchers.Default) }
    single { RewardsDatabase.build(androidContext()) }
    single<RewardsRemote> { FakeRewardsRemote() }
    single<RewardsRepository> { OfflineFirstRewardsRepository(db = get(), remote = get(), appScope = get()) }

    viewModelOf(::QuestsViewModel)
    viewModelOf(::RewardsViewModel)
    viewModelOf(::MyVouchersViewModel)
}
