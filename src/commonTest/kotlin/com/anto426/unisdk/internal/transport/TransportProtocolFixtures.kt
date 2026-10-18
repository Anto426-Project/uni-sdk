package com.anto426.unisdk.internal.transport

import com.anto426.unisdk.backend.*
import com.anto426.unisdk.model.*
import com.anto426.unisdk.session.*
import com.anto426.unisdk.transport.*
import com.anto426.unisdk.errors.*
import com.anto426.unisdk.platform.*
import com.anto426.unisdk.internal.engine.*
import com.anto426.unisdk.internal.logging.*
import com.anto426.unisdk.internal.network.*
import com.anto426.unisdk.internal.session.*
import com.anto426.unisdk.internal.academic.*
import com.anto426.unisdk.internal.professor.*
import com.anto426.unisdk.internal.profile.*
import com.anto426.unisdk.internal.survey.*
import com.anto426.unisdk.internal.content.*
import com.anto426.unisdk.internal.update.*

/** Sanitized captures documenting the PHP contract; no real account or session data belongs here. */
internal object TransportProtocolFixtures {
    const val ROUTE_SELECTION_PAGE = """
        <html><body>
          <form action="crea_prenotazioni.php" method="post">
            <input name="matr" value="000000" />
            <input name="username" value="fixture-user" />
            <input name="sid" value="fixture-sid" />
            <input name="iid" value="42" />
            <input name="tratta_des" value="Terminal - Campus" />
            <input name="ditta" value="Fixture Transport" />
            <input name="navetta_des" value="Linea A" />
            <input name="codicecorsa" value="A01" />
            <input name="ok" value="1" />
          </form>
        </body></html>
    """

    const val FINALIZE_PAGE = """
        <html><body>
          <form action="prenota.php" method="post">
            <input name="matr" value="000000" />
            <input name="username" value="fixture-user" />
            <input name="sid" value="fixture-sid" />
            <input name="iid" value="42" />
            <input name="tratta_des" value="Terminal - Campus" />
            <input name="ditta" value="Fixture Transport" />
            <input name="navetta_des" value="Linea A" />
            <input name="codicecorsa" value="A01" />
          </form>
        </body></html>
    """
}
