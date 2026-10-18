package com.anto426.unisdk.internal.engine

import com.anto426.unisdk.backend.*
import com.anto426.unisdk.model.*
import com.anto426.unisdk.session.*
import com.anto426.unisdk.transport.*
import com.anto426.unisdk.errors.*
import com.anto426.unisdk.platform.*
import com.anto426.unisdk.internal.logging.*
import com.anto426.unisdk.internal.network.*
import com.anto426.unisdk.internal.session.*
import com.anto426.unisdk.internal.academic.*
import com.anto426.unisdk.internal.professor.*
import com.anto426.unisdk.internal.profile.*
import com.anto426.unisdk.internal.survey.*
import com.anto426.unisdk.internal.content.*
import com.anto426.unisdk.internal.transport.*
import com.anto426.unisdk.internal.update.*

internal typealias HttpJsonResponse = UniBackendEngine.HttpJsonResponse
internal typealias TransportHttpResponse = UniBackendEngine.TransportHttpResponse
internal typealias TransportDateVariants = UniBackendEngine.TransportDateVariants
internal typealias TransportRouteOption = UniBackendEngine.TransportRouteOption
internal typealias TransportSessionBookingContext =
        UniBackendEngine.TransportSessionBookingContext

internal typealias BookedExamRoundParams = UniBackendEngine.BookedExamRoundParams
